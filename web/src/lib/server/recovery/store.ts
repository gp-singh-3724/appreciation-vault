/**
 * Account recovery and vault handover, as typed operations.
 *
 * Read `./schema.sql` first — it holds the design and the SQL, and it explains
 * why none of this needs the service-role key, a GoTrue admin call, or a fourth
 * function granted to `anon`.
 *
 * ── Why this module takes a transport instead of importing one ──────────────
 *
 * The organizer surface already has a PostgREST client at
 * `src/routes/o/_server/rest.ts`, which runs every call as the signed-in user
 * so RLS and the GRANTs are the enforcement. This module needs exactly that,
 * but importing a route's colocated helper from `$lib` would invert the
 * dependency and quietly make `$lib` unusable outside `/o`.
 *
 * So the caller passes the one function this needs. Every route under
 * /o/(signed-in)/account is three lines of wiring, and this file stays a pure
 * unit of domain logic with no HTTP in it.
 *
 * ── Failure is data here, not exceptions ────────────────────────────────────
 *
 * Every operation returns a discriminated result rather than throwing. That is
 * not a style preference: the outcomes are things a person has to be told
 * plainly — "that code does not work", "you already have a vault" — and a page
 * that renders an exception as "something went wrong" is exactly the wrong
 * answer for somebody trying to get back into a dead relative's messages.
 *
 * The single exception is `schemaMissing`, which means the migration in
 * `./schema.sql` has not been applied. It is a deployment state, not a user
 * error, and the routes say so in plain words rather than pretending the code
 * was wrong.
 */

import { codeHashHex, mintCode, type CodeKind } from './code';

/**
 * The one thing this module needs from the outside: call a `public` RPC as the
 * signed-in organizer. Shaped to match `rpc()` in `routes/o/_server/rest.ts`
 * with its context already bound.
 */
export type RecoveryRpc = <T>(
	name: string,
	args: Record<string, unknown>,
	operation: string
) => Promise<T>;

/** True when PostgREST reports the function does not exist (PGRST202). */
function isMissingFunction(error: unknown): boolean {
	return (
		typeof error === 'object' &&
		error !== null &&
		'isMissingFunction' in error &&
		(error as { isMissingFunction: boolean }).isMissingFunction === true
	);
}

export type AdoptReason =
	| 'adopted'
	| 'already_yours'
	| 'no_such_code'
	| 'no_such_person'
	| 'not_signed_in'
	| 'claimed_by_other'
	| 'account_not_empty';

export type AdoptResult =
	| { readonly outcome: 'adopted'; readonly personId: string; readonly vaultId: string | null }
	| { readonly outcome: 'already_yours'; readonly vaultId: string | null }
	| { readonly outcome: 'refused'; readonly reason: AdoptReason }
	| { readonly outcome: 'schemaMissing' };

interface RawAdopt {
	ok?: boolean;
	reason?: string;
	person_id?: string;
	vault_id?: string | null;
}

function toAdoptResult(raw: RawAdopt | null): AdoptResult {
	const reason = (raw?.reason ?? 'no_such_code') as AdoptReason;
	if (raw?.ok === true && reason === 'adopted' && raw.person_id) {
		return { outcome: 'adopted', personId: raw.person_id, vaultId: raw.vault_id ?? null };
	}
	if (raw?.ok === true && reason === 'already_yours') {
		return { outcome: 'already_yours', vaultId: raw.vault_id ?? null };
	}
	return { outcome: 'refused', reason };
}

/* ------------------------------------------------------------------------- */
/* What the account has                                                       */
/* ------------------------------------------------------------------------- */

export interface RecoveryFactors {
	readonly personId: string;
	readonly vaultId: string | null;
	/**
	 * Whether a mailbox is attached at all. Never the address itself: TECH.md §6
	 * keeps addresses out of anything that might be logged, and the UI has
	 * nothing to say that needs one — the person knows which mailbox they signed
	 * in with, and if they do not, showing it to whoever is holding the phone is
	 * not a help.
	 */
	readonly hasEmail: boolean;
	readonly emailConfirmed: boolean;
	readonly hasRecoveryCode: boolean;
	readonly codeIssuedAt: string | null;
}

export type FactorsResult =
	| { readonly outcome: 'ok'; readonly factors: RecoveryFactors }
	| { readonly outcome: 'schemaMissing' }
	| { readonly outcome: 'noPerson' };

export async function readFactors(rpc: RecoveryRpc): Promise<FactorsResult> {
	let raw: {
		ok?: boolean;
		person_id?: string;
		vault_id?: string | null;
		has_email?: boolean;
		email_confirmed?: boolean;
		has_recovery_code?: boolean;
		code_issued_at?: string | null;
	} | null;

	try {
		raw = await rpc('recovery_factors', {}, 'recovery.factors');
	} catch (error) {
		if (isMissingFunction(error)) return { outcome: 'schemaMissing' };
		throw error;
	}

	if (!raw?.ok || !raw.person_id) return { outcome: 'noPerson' };

	return {
		outcome: 'ok',
		factors: {
			personId: raw.person_id,
			vaultId: raw.vault_id ?? null,
			hasEmail: raw.has_email === true,
			emailConfirmed: raw.email_confirmed === true,
			hasRecoveryCode: raw.has_recovery_code === true,
			codeIssuedAt: raw.code_issued_at ?? null
		}
	};
}

/* ------------------------------------------------------------------------- */
/* The recovery code                                                          */
/* ------------------------------------------------------------------------- */

export type IssueResult =
	| { readonly outcome: 'issued'; readonly code: string }
	| { readonly outcome: 'schemaMissing' }
	| { readonly outcome: 'refused' };

/**
 * Mints a code, sends only its hash, and returns the code to be shown ONCE.
 *
 * The code is generated here rather than in Postgres — unlike
 * `create_collection_link`, which uses `app.mint_secret()`. Two reasons, and
 * the first is the real one:
 *
 *   1. A value passed as an RPC parameter is a value in a statement log. The
 *      link secret is minted server-side precisely so it never travels as a
 *      parameter; the same argument applied in the other direction says mint
 *      the recovery code here and send the hash, so the code never exists in
 *      the database's world at all.
 *   2. The format is a presentation concern — an alphabet chosen so people can
 *      read their own handwriting — and formatting does not belong in SQL.
 *
 * Issuing revokes the previous code inside the same transaction, so there is
 * never a moment with two live codes and never one with none.
 */
export async function issueRecoveryCode(rpc: RecoveryRpc): Promise<IssueResult> {
	const code = mintCode('recovery');
	const hash = await codeHashHex(code);

	let raw: { ok?: boolean } | null;
	try {
		raw = await rpc('issue_recovery_code', { p_code_hash: hash }, 'recovery.issue');
	} catch (error) {
		if (isMissingFunction(error)) return { outcome: 'schemaMissing' };
		throw error;
	}

	if (raw?.ok !== true) return { outcome: 'refused' };
	return { outcome: 'issued', code };
}

export type RevokeResult =
	| { readonly outcome: 'revoked'; readonly had: boolean }
	| { readonly outcome: 'schemaMissing' };

export async function revokeRecoveryCode(rpc: RecoveryRpc): Promise<RevokeResult> {
	let raw: { ok?: boolean; revoked?: number } | null;
	try {
		raw = await rpc('revoke_recovery_code', {}, 'recovery.revoke');
	} catch (error) {
		if (isMissingFunction(error)) return { outcome: 'schemaMissing' };
		throw error;
	}
	return { outcome: 'revoked', had: (raw?.revoked ?? 0) > 0 };
}

/**
 * Redeem a recovery code as the CURRENTLY SIGNED-IN account.
 *
 * The person signed in with whatever mailbox they can reach today, which gave
 * them an empty account; this moves their real person row onto it and discards
 * the empty one. See `./schema.sql` for why that is the whole design.
 */
export async function redeemRecoveryCode(
	rpc: RecoveryRpc,
	typed: string
): Promise<AdoptResult> {
	return await adopt(rpc, 'redeem_recovery_code', typed, 'recovery.redeem');
}

/* ------------------------------------------------------------------------- */
/* Vault handover                                                             */
/* ------------------------------------------------------------------------- */

export type HandoverResult =
	| { readonly outcome: 'issued'; readonly code: string }
	| { readonly outcome: 'alreadyHasAccount' }
	| { readonly outcome: 'schemaMissing' }
	| { readonly outcome: 'refused' };

/**
 * Mint the code that lets a recipient take ownership of the vault a collection
 * created for them.
 *
 * `create_collection` (0005) makes a `person` with no `auth_user_id` and a
 * vault they own, because a recipient is usually a surprise and has never
 * heard of this product. Without a handover there is no door into that vault,
 * and the messages sit in a room with no key — which is the failure this whole
 * area exists to prevent.
 *
 * The database refuses if the recipient has since signed in: from that moment
 * the vault is theirs, and an organizer-minted code must never be able to take
 * it back.
 */
export async function createVaultClaim(
	rpc: RecoveryRpc,
	collectionId: string,
	expiresAt: string | null = null
): Promise<HandoverResult> {
	const code = mintCode('handover');
	const hash = await codeHashHex(code);

	let raw: { ok?: boolean; reason?: string } | null;
	try {
		raw = await rpc(
			'create_vault_claim',
			{ p_collection_id: collectionId, p_code_hash: hash, p_expires_at: expiresAt },
			'recovery.claim.create'
		);
	} catch (error) {
		if (isMissingFunction(error)) return { outcome: 'schemaMissing' };
		throw error;
	}

	if (raw?.ok === true) return { outcome: 'issued', code };
	if (raw?.reason === 'already_has_account') return { outcome: 'alreadyHasAccount' };
	return { outcome: 'refused' };
}

/** Redeem a handover code as the currently signed-in account. */
export async function claimVault(rpc: RecoveryRpc, typed: string): Promise<AdoptResult> {
	return await adopt(rpc, 'claim_vault', typed, 'recovery.claim.redeem');
}

/* ------------------------------------------------------------------------- */

async function adopt(
	rpc: RecoveryRpc,
	fn: string,
	typed: string,
	operation: string
): Promise<AdoptResult> {
	const hash = await codeHashHex(typed);
	let raw: RawAdopt | null;
	try {
		raw = await rpc(fn, { p_code_hash: hash }, operation);
	} catch (error) {
		if (isMissingFunction(error)) return { outcome: 'schemaMissing' };
		throw error;
	}
	return toAdoptResult(raw);
}

/** Re-exported so routes need one import. */
export { mintCode, isPlausibleCode } from './code';
export type { CodeKind };
