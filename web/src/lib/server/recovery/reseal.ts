/**
 * THE SINGLE HARDEST PART OF DOOR B: moving a sealed body between two vaults.
 *
 * Door B is the consented join — "these messages were collected for you, add
 * them to your vault?" — and it is the only door in the product that MOVES
 * rows. Door A never moves one, which is why all the care is here and nowhere
 * else.
 *
 * ── WHY A CROSS-VAULT MOVE CANNOT BE `update item set vault_id = …` ─────────
 *
 * `crypto/envelope.ts` seals each body under a PER-VAULT data key, with AAD
 * binding `(vault_id, item_id, key_version)`:
 *
 *     av.item.v1\n<vault_id>\n<item_id>\n<key_version>
 *
 * That AAD is the whole return on the envelope design — it is what turns "copy
 * a ciphertext into another vault's row and read someone else's message under
 * your own ACL" into an `OperationError` from the GCM tag check. It also means
 * that the instant `vault_id` changes, the ciphertext in that row stops
 * opening. Not "might"; cannot. The tag is computed over the old vault id.
 *
 * A plain `UPDATE` of `vault_id` on a sealed row therefore does not migrate a
 * message. It destroys it, silently, and the failure does not surface until
 * somebody opens their mother's words on a birthday and gets an error. That is
 * precisely the class of loss this product says it must never have.
 *
 * ── SO THE MOVE IS: OPEN UNDER THE SOURCE, RESEAL UNDER THE DESTINATION ─────
 *
 * For every sealed item, in this order:
 *
 *   1. open  with (from_vault_id, item_id, old_key_version) and the source
 *      vault's DEK at that version — the same call `open_for_export` rows take
 *      on the reveal path (`reveal/open.ts`);
 *   2. seal  with (to_vault_id, item_id, ACTIVE key version of the destination
 *      vault) and the destination vault's active DEK;
 *   3. hand SQL both the new ciphertext and the new key version, so the single
 *      transaction that re-parents the row writes the body that matches the
 *      row's new identity in the same statement.
 *
 * The item id does not change, which is what makes the manifest able to undo
 * it: `item.collection_id` identifies every row the join moved, and the
 * `recovery_event` manifest records collection, from-vault, to-vault and the
 * key_version on both sides. An undo is the same three steps with the vault
 * ids swapped.
 *
 * ── ALL OR NOTHING ─────────────────────────────────────────────────────────
 *
 * This module returns a complete set of resealed bodies or it throws. There is
 * no "skip the ones that would not open" branch, and there must never be: a
 * join that moved thirteen of fourteen messages and lost the fourteenth is
 * worse than a join that did not happen, because the fourteenth is gone from
 * the place it used to be and the person has no way to know it existed.
 * `claim_join` makes the same promise on its side — an item carrying
 * `body_sealed` with no entry in this set aborts the whole move.
 *
 * ── WHAT IS TRUE TODAY, SAID PLAINLY ───────────────────────────────────────
 *
 * Nothing in `web/` or `worker/` seals on ingest. `create_collection` does not
 * provision a vault key, `submit_contribution` writes plaintext `body` jsonb,
 * and the only code that ever writes `body_sealed` is the worker's rotation
 * pass, which is invoked per vault and has never been pointed at a gift vault.
 * So in the deployment as it stands, `sealedCount` is zero and this module does
 * nothing on every real join.
 *
 * It is built anyway, and it is built now, because the day the reseal pass is
 * switched on (`TECH.md` §6) is the day a Door B that ignored sealing starts
 * destroying vaults — and there is no way to tell from the outside which day
 * that is. A dry path with a test is cheap; discovering this from a support
 * ticket is not.
 */

import { fromPgBytea, toPgBytea, type ItemBody } from '../crypto/envelope';
import type { KeyWrapper } from '../crypto/keywrapper';
import { VaultKeyService, type VaultKeyRow, type VaultKeyStore } from '../crypto/vault-keys';

/**
 * One row of the join's body read — deliberately the same shape
 * `open_for_export` (0006) returns, so there is one row shape on every path
 * that opens a body and `reveal/open.ts` and this file cannot drift.
 *
 * `body` non-null means the row is still plaintext and needs nothing from this
 * module: SQL moves it with the ordinary `vault_id` update, because there is no
 * AAD to invalidate.
 */
export interface JoinBodyRow {
	readonly item_id: string;
	readonly body: unknown;
	readonly body_sealed: string | null;
	readonly body_key_version: number | null;
	/** The SOURCE vault's key material at `body_key_version`. */
	readonly wrapped_dek: string | null;
	readonly wrap_alg: string | null;
	readonly kms_key_id: string | null;
}

/**
 * The destination vault's ACTIVE key, read in the same call as the rows above.
 *
 * It has to come from the database rather than from `VaultKeyStore.material`,
 * for the same reason the three audited decrypt paths return their key columns
 * inline: a second round trip for the key is a second place the wrong vault's
 * key could be fetched. Null means the destination vault has never been
 * provisioned a key — which is fine when nothing is sealed and fatal when
 * something is, and this module is the one that says so.
 */
export interface DestinationKey {
	readonly version: number;
	readonly wrapped_dek: string;
	readonly wrap_alg: string;
	readonly kms_key_id: string;
}

/** What `claim_join(p_resealed)` takes: one entry per sealed item, and no others. */
export interface ResealedBody {
	readonly item_id: string;
	/** Postgres bytea hex, `\x…`. */
	readonly sealed: string;
	/** The DESTINATION vault's active version, which SQL re-checks before writing. */
	readonly key_version: number;
}

export type ResealErrorCode =
	| 'no_destination_key'
	| 'source_key_missing'
	| 'body_unopenable'
	| 'reseal_failed';

export class ResealError extends Error {
	override readonly name = 'ResealError';
	readonly code: ResealErrorCode;

	constructor(message: string, code: ResealErrorCode) {
		// Never carries a body, a ciphertext or key bytes: this message is
		// written on the assumption it reaches a log (TECH.md §6).
		super(message);
		this.code = code;
	}
}

/**
 * Key material arrives with every row, exactly as it does on the reveal path,
 * so reaching the store is a bug and it says so rather than quietly asking the
 * database for a key nobody checked the scope of.
 */
const noStore: VaultKeyStore = {
	async material() {
		throw new Error('join: key material must come from the claim_join_bodies row');
	},
	async provision() {
		throw new Error('join: never provisions keys');
	}
};

function isBody(value: unknown): value is ItemBody {
	return (
		typeof value === 'object' &&
		value !== null &&
		typeof (value as ItemBody).what_happened === 'string' &&
		typeof (value as ItemBody).why_it_mattered === 'string'
	);
}

export interface ResealOptions {
	readonly fromVaultId: string;
	readonly toVaultId: string;
	/** Built lazily: a join with nothing sealed needs no KMS at all. */
	readonly wrapper: () => KeyWrapper;
	readonly destinationKey: DestinationKey | null;
}

/**
 * Every sealed row in `rows`, opened under the source vault and resealed under
 * the destination's active key. Plaintext rows are ignored — they carry no AAD
 * and SQL moves them unaided.
 *
 * Returns an empty array when nothing is sealed, WITHOUT touching the wrapper,
 * which is what keeps a join possible on a deployment with no KMS configured
 * at all. That is the ordinary case today.
 */
export async function resealForJoin(
	rows: readonly JoinBodyRow[],
	options: ResealOptions
): Promise<ResealedBody[]> {
	const sealed = rows.filter((row) => row.body === null || row.body === undefined);
	if (sealed.length === 0) return [];

	if (options.destinationKey === null) {
		throw new ResealError(
			'the destination vault has no active key to reseal under',
			'no_destination_key'
		);
	}

	let wrapper: KeyWrapper;
	try {
		wrapper = options.wrapper();
	} catch {
		throw new ResealError('no key wrapper is configured', 'no_destination_key');
	}
	const service = new VaultKeyService(noStore, wrapper);

	const destination: VaultKeyRow = {
		version: options.destinationKey.version,
		wrappedDek: fromPgBytea(options.destinationKey.wrapped_dek),
		wrapAlg: options.destinationKey.wrap_alg,
		kmsKeyId: options.destinationKey.kms_key_id,
		state: 'active'
	};

	const out: ResealedBody[] = [];
	for (const row of sealed) {
		if (
			typeof row.body_sealed !== 'string' ||
			typeof row.body_key_version !== 'number' ||
			typeof row.wrapped_dek !== 'string' ||
			typeof row.wrap_alg !== 'string' ||
			typeof row.kms_key_id !== 'string'
		) {
			// Sealed with no live key beside it: the source key was retired without
			// a reseal, or the row is malformed. Either way the body cannot be
			// opened, and a join that dropped it would lose a message.
			throw new ResealError('a sealed body has no live source key', 'source_key_missing');
		}

		const source: VaultKeyRow = {
			version: row.body_key_version,
			wrappedDek: fromPgBytea(row.wrapped_dek),
			wrapAlg: row.wrap_alg,
			kmsKeyId: row.kms_key_id,
			state: 'active'
		};

		let body: ItemBody;
		try {
			// The (vaultId, itemId, keyVersion) triple IS the AAD, so passing the
			// SOURCE vault id here is not bookkeeping — it is the check that this
			// ciphertext belongs to the row it arrived in.
			body = await service.open(
				options.fromVaultId,
				row.item_id,
				row.body_key_version,
				fromPgBytea(row.body_sealed),
				source
			);
		} catch {
			throw new ResealError('a sealed body did not open under its own key', 'body_unopenable');
		}
		if (!isBody(body)) {
			throw new ResealError('a sealed body opened to the wrong shape', 'body_unopenable');
		}

		try {
			const key = await service.dek(
				options.toVaultId,
				options.destinationKey.version,
				destination
			);
			const { sealBody } = await import('../crypto/envelope');
			const ciphertext = await sealBody(key, body, {
				// The new identity, in full. Every one of the three fields has
				// changed or must be restated: the vault is the destination, the item
				// keeps its id (which is what lets the manifest undo this), and the
				// version is the destination's ACTIVE one, never the source's.
				vaultId: options.toVaultId,
				itemId: row.item_id,
				keyVersion: options.destinationKey.version
			});
			out.push({
				item_id: row.item_id,
				sealed: toPgBytea(ciphertext),
				key_version: options.destinationKey.version
			});
		} catch (error) {
			if (error instanceof ResealError) throw error;
			throw new ResealError('a body could not be resealed for the new vault', 'reseal_failed');
		}
	}

	// One entry per sealed row, or this function threw. `claim_join` counts the
	// same thing on its side and aborts if the two disagree — a half-move is the
	// one outcome neither tier may produce.
	return out;
}
