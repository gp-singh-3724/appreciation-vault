/**
 * Door B, end to end: preview → (reseal, if anything is sealed) → move.
 *
 * Three tiers have to co-operate for one cross-vault move, and this file is the
 * only place that knows all three:
 *
 *   * the SIGNED-IN caller's own PostgREST session answers "what would join"
 *     and performs the move, because both are scoped by `auth.uid()` and
 *     neither may be reachable with a key that bypasses RLS;
 *   * a SERVICE-ROLE port reads the sealed bodies and the destination vault's
 *     key material, because `open_for_*` and `vault_key_material` are
 *     service_role-only by construction (0006) and an authenticated GRANT on
 *     either would be the largest privilege expansion in the product;
 *   * WebCrypto, in this process, does the open-and-reseal, because the
 *     plaintext DEK exists only inside KMS and in the memory of a process that
 *     has just unwrapped it.
 *
 * The port is an interface rather than an import so that this file, which holds
 * every decision worth testing, runs under `node --test` with no network, no
 * KMS and no container — the same seam `reveal/resolve.ts` uses.
 *
 * ── THE ORDER IS NOT ARBITRARY ─────────────────────────────────────────────
 *
 * The reseal happens BEFORE the move, and its output is an argument TO the
 * move. That is what makes the whole thing survivable: if a body will not open,
 * nothing has moved yet and the person is told the truth. The alternative —
 * move first, reseal after — has a window in which the rows are in the new
 * vault with ciphertext bound to the old one, and a crash inside that window is
 * a vault of messages that will never open again.
 *
 * ── NOTHING IS SEALED TODAY ────────────────────────────────────────────────
 *
 * `create_collection` provisions no vault key and `submit_contribution` writes
 * plaintext `body` jsonb, so `sealedCount` is 0 on every real join: the port is
 * never touched, no KMS is needed, and `claim_join` is handed an empty array.
 * `./reseal.ts` says why the other path is built anyway, and it is not
 * optimism — it is that the day the reseal pass is switched on must not also be
 * the day Door B starts destroying vaults.
 */

import { log } from '$lib/log';
import type { DestinationKey, JoinBodyRow, ResealedBody } from './reseal';
import { resealForJoin, ResealError } from './reseal';
import {
	claimJoin,
	previewClaimJoin,
	type ClaimPresented,
	type JoinNonSuccess,
	type JoinPreview,
	type RecoveryRpc
} from './store';

/**
 * Everything a SEALED join needs that this module refuses to import: the
 * service-role read of the bodies, and the key wrapper.
 *
 * `null` deps are a deployment with no service-role key or no KMS. That is
 * correct and survivable while nothing is sealed, and must become a refusal —
 * with nothing moved — the moment something is.
 */
export interface JoinResealPort {
	/**
	 * The collection's bodies with the SOURCE vault's key material beside each
	 * (the `open_for_export` row shape), plus the DESTINATION vault's active
	 * key.
	 *
	 * `toVaultId` is passed in rather than looked up because the only safe
	 * source for it is `claim_join_preview`, which runs as the caller and can
	 * therefore only ever name the caller's own vault. Nothing here may take a
	 * vault id from a form.
	 */
	bodies(
		presented: ClaimPresented,
		toVaultId: string
	): Promise<{ rows: JoinBodyRow[]; destinationKey: DestinationKey | null }>;
	/** Built lazily by the port; throws when this deployment has no wrapper. */
	wrapper(): import('../crypto/keywrapper').KeyWrapper;
}

export interface JoinDeps {
	/** The signed-in caller's `public` RPC, exactly as `claimVault` takes. */
	readonly rpc: RecoveryRpc;
	/** `null` on a deployment that cannot reseal. See above. */
	readonly reseal: JoinResealPort | null;
}

/**
 * Everything that is not "here is a collection", in the shape the route needs.
 *
 * `store.ts`'s three refusals, plus one this tier owns and the database cannot
 * know about. Both members that carry a `reason` are in here TOGETHER and on
 * purpose: a route that has handled the success case and the two silent ones
 * is left with exactly this, and the compiler can see that every one of these
 * has a `reason` to render. That is why the outcome union is split in two
 * below rather than left as one bag containing both success words.
 */
export type JoinRefusal =
	| { readonly outcome: 'already_yours' }
	| { readonly outcome: 'nothing_to_join' }
	/** The database said no: spent link, revoked link, no such link. */
	| { readonly outcome: 'refused'; readonly reason: string }
	/**
	 * The join could not be PREPARED — no service-role key, no key wrapper, a
	 * body that would not open. NOTHING HAS MOVED, and the link is unspent.
	 * Kept distinct from `refused` because the true answer is "not now", not
	 * "that link does not work", and because a person is entitled to know their
	 * messages are still exactly where they were.
	 */
	| { readonly outcome: 'unavailable'; readonly reason: string };

/** What `previewJoin` can answer. There is something to join, and NOTHING has been done about it. */
export type JoinOffer = { readonly outcome: 'available'; readonly preview: JoinPreview } | JoinRefusal;

/** What `performJoin` can answer. `joined` means the rows have moved and the link is spent. */
export type JoinMoved = { readonly outcome: 'joined'; readonly preview: JoinPreview } | JoinRefusal;

export type JoinOutcome = JoinOffer | JoinMoved;

/**
 * `store.ts`'s refusals, widened to this tier's. Every member is carried across
 * unchanged — the only difference between the two types is that `unavailable`
 * exists only here, because only this tier can fail to PREPARE a join.
 */
function refusal(result: JoinNonSuccess): JoinRefusal {
	return result;
}

/**
 * WHAT WOULD JOIN, and nothing else.
 *
 * No row moves, no `recipient_link.claimed_at` is written, no `recovery_event`
 * is recorded. Calling this twice is the same as calling it once, and calling
 * it and then closing the tab leaves the link exactly as usable as it was —
 * which is the whole reason the product is allowed to ask the question at all.
 */
export async function previewJoin(deps: JoinDeps, presented: ClaimPresented): Promise<JoinOffer> {
	const result = await previewClaimJoin(deps.rpc, presented);
	return result.outcome === 'available' ? result : refusal(result);
}

/**
 * THE DELIBERATE ACT. Called only from a second, explicit submission — never
 * from the claim action, never from a load, never as a consequence of anything
 * the person did not press.
 */
export async function performJoin(deps: JoinDeps, presented: ClaimPresented): Promise<JoinMoved> {
	/*
	 * PREVIEWED AGAIN, SERVER-SIDE, IMMEDIATELY BEFORE THE MOVE.
	 *
	 * The offer the person saw was rendered from an earlier request and may be
	 * minutes old; between then and now the link can have been revoked, or the
	 * person row claimed by somebody else. This is also the only place
	 * `toVaultId` and `fromVaultId` may come from: they are two thirds of the
	 * AAD of every reseal below, and a form-supplied destination would be a
	 * write-into-any-vault primitive wearing the costume of a hidden field.
	 */
	const previewed = await previewClaimJoin(deps.rpc, presented);
	if (previewed.outcome !== 'available') return refusal(previewed);
	const preview = previewed.preview;

	let resealed: ResealedBody[] = [];
	if (preview.sealedCount > 0) {
		if (deps.reseal === null) {
			log('error', 'vault_join_reseal_unconfigured', {});
			return { outcome: 'unavailable', reason: 'reseal_unconfigured' };
		}
		try {
			const { rows, destinationKey } = await deps.reseal.bodies(presented, preview.toVaultId);
			resealed = await resealForJoin(rows, {
				fromVaultId: preview.fromVaultId,
				toVaultId: preview.toVaultId,
				wrapper: () => deps.reseal!.wrapper(),
				destinationKey
			});
		} catch (error) {
			/*
			 * NOTHING HAS MOVED. Logged by code, never with a body, an item id or
			 * key bytes (TECH.md §6).
			 */
			const code = error instanceof ResealError ? error.code : 'reseal_failed';
			log('error', 'vault_join_reseal_failed', { code });
			return { outcome: 'unavailable', reason: 'reseal_failed' };
		}
		if (resealed.length !== preview.sealedCount) {
			/*
			 * The two tiers disagree about how many bodies are sealed — a row was
			 * sealed between the preview and the read, or one of the counts is
			 * wrong. Refusing is the only safe answer: `claim_join` aborts on a
			 * short set anyway, and arriving there with one is how a half-move
			 * would be attempted.
			 */
			log('error', 'vault_join_reseal_incomplete', {});
			return { outcome: 'unavailable', reason: 'reseal_failed' };
		}
	}

	const moved = await claimJoin(deps.rpc, presented, resealed);
	return moved.outcome === 'joined' ? moved : refusal(moved);
}
