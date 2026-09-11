/**
 * Account recovery and vault claiming, as typed operations over 0010.
 *
 * Read `supabase/migrations/0010_vault_claim.sql` first — its header holds the
 * trust model, and it explains why none of this needs the service-role key, a
 * GoTrue admin call, or a fourth function granted to `anon`.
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
 * Every outcome a person has to be told plainly — "that does not work", "you
 * already have a vault with things in it" — comes back as a discriminated
 * result. `claim_vault` (0010 §6) raises SQLSTATEs for its refusals, and they
 * are folded into the same shape here, so a page never renders an exception as
 * "something went wrong" to somebody trying to get into a dead relative's
 * messages. Anything that is NOT one of those known answers — the database
 * unreachable, a schema this deployment does not have — is thrown, and the
 * route fails loudly. There is no "not switched on yet" branch any more: 0010
 * is applied, or the deployment is broken.
 */

import { revealSecretFrom } from '../reveal/secret';
import { codeHashHex, isPlausibleCode, mintCode, normaliseCode, type CodeKind } from './code';

/**
 * The one thing this module needs from the outside: call a `public` RPC as the
 * signed-in organizer. Shaped to match `rpc()` in `routes/o/_server/rest.ts`
 * with its context already bound. It throws that module's `RestError`, which
 * carries PostgREST's `code` — read structurally below, so this file does not
 * import from a route.
 */
export type RecoveryRpc = <T>(
	name: string,
	args: Record<string, unknown>,
	operation: string
) => Promise<T>;

function sqlstateOf(error: unknown): string | null {
	if (typeof error !== 'object' || error === null || !('code' in error)) return null;
	const code = (error as { code: unknown }).code;
	return typeof code === 'string' ? code : null;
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
	| { readonly outcome: 'refused'; readonly reason: AdoptReason };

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
	| { readonly outcome: 'noPerson' };

export async function readFactors(rpc: RecoveryRpc): Promise<FactorsResult> {
	const raw = await rpc<{
		ok?: boolean;
		person_id?: string;
		vault_id?: string | null;
		has_email?: boolean;
		email_confirmed?: boolean;
		has_recovery_code?: boolean;
		code_issued_at?: string | null;
	} | null>('recovery_factors', {}, 'recovery.factors');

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
	const raw = await rpc<{ ok?: boolean } | null>(
		'issue_recovery_code',
		{ p_code_hash: hash },
		'recovery.issue'
	);
	if (raw?.ok !== true) return { outcome: 'refused' };
	return { outcome: 'issued', code };
}

export interface RevokeResult {
	readonly outcome: 'revoked';
	readonly had: boolean;
}

export async function revokeRecoveryCode(rpc: RecoveryRpc): Promise<RevokeResult> {
	const raw = await rpc<{ ok?: boolean; revoked?: number } | null>(
		'revoke_recovery_code',
		{},
		'recovery.revoke'
	);
	return { outcome: 'revoked', had: (raw?.revoked ?? 0) > 0 };
}

/**
 * Redeem a recovery code as the CURRENTLY SIGNED-IN account.
 *
 * The person signed in with whatever mailbox they can reach today, which gave
 * them an empty account; this moves their real person row onto it and releases
 * the empty one. 0010 §3–4 for why that is the whole design. The code is sent
 * as its hash; a wrong, spent and revoked code are one answer.
 */
export async function redeemRecoveryCode(
	rpc: RecoveryRpc,
	typed: string
): Promise<AdoptResult> {
	const hash = await codeHashHex(typed);
	const raw = await rpc<RawAdopt | null>(
		'redeem_recovery_code',
		{ p_code_hash: hash },
		'recovery.redeem'
	);
	return toAdoptResult(raw);
}

/* ------------------------------------------------------------------------- */
/* Vault claim                                                                */
/* ------------------------------------------------------------------------- */

export type HandoverResult =
	| { readonly outcome: 'issued'; readonly code: string }
	| { readonly outcome: 'alreadyHasAccount' }
	| { readonly outcome: 'refused' };

/**
 * Mint the handover code: claim authority for a recipient who cannot find the
 * reveal link. It is a `recipient_link` row of kind `handover` (0010 §5) — it
 * claims exactly as the reveal link does, and it never opens the reveal page.
 *
 * `create_collection` (0005) makes a `person` with no `auth_user_id` and a
 * vault they own, because a recipient is usually a surprise and has never
 * heard of this product. The reveal link is the ordinary door into that vault;
 * this is the spare key, for when the link is lost.
 *
 * The database refuses if the recipient has since bound an account: from that
 * moment the vault is theirs, and an organizer-minted code must never be able
 * to take it back — `claim_vault` would refuse it anyway (AV003); saying so at
 * mint time is kinder.
 */
export async function createVaultClaim(
	rpc: RecoveryRpc,
	collectionId: string,
	expiresAt: string | null = null
): Promise<HandoverResult> {
	const code = mintCode('handover');
	const hash = await codeHashHex(code);
	const raw = await rpc<{ ok?: boolean; reason?: string } | null>(
		'create_vault_claim',
		{ p_collection_id: collectionId, p_code_hash: hash, p_expires_at: expiresAt },
		'recovery.claim.create'
	);
	if (raw?.ok === true) return { outcome: 'issued', code };
	if (raw?.reason === 'already_has_account') return { outcome: 'alreadyHasAccount' };
	return { outcome: 'refused' };
}

/**
 * What a claimant can present: the reveal link's secret, or a handover code.
 * Both are `recipient_link` rows; `claim_vault(p_reveal_token)` hashes what
 * it is given and looks the row up. A handover code goes across NORMALISED
 * (`./code.ts`), because that is the string whose sha256 was stored.
 */
export type ClaimPresented =
	| { readonly kind: 'reveal'; readonly secret: string }
	| { readonly kind: 'handover'; readonly code: string };

/**
 * What a person typed or pasted into the claim form, classified.
 *
 * THE ORDER MATTERS, and it was found by running it. A handover code is
 * `AVH-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX` — 33 characters of letters, digits and
 * dashes — which also satisfies the reveal secret's SHAPE (`LinkSecret`
 * allows `-` and `_`, 32–128 long). Classified as a secret it goes across
 * raw, its sha256 matches nothing, and the person is told their code does
 * not work. So the code is tried first: it is exact-length (24 of the
 * Crockford alphabet after normalisation), and a 64-hex secret normalises to
 * 64, never 24. Only then is the input read as a link or a bare secret.
 */
export function parsePresented(input: string): ClaimPresented | null {
	const typed = input.trim();
	if (typed.length === 0) return null;
	if (isPlausibleCode(typed)) return { kind: 'handover', code: typed };
	const secret = revealSecretFrom(typed);
	if (secret !== null) return { kind: 'reveal', secret };
	return null;
}

/**
 * Bind the vault a link names to the currently signed-in account. Once.
 *
 * `claim_vault` (0010 §6) refuses with SQLSTATEs rather than `{ok:false}`:
 *
 *   AV003  the person row is already bound to a different account. The link
 *          still opens the reveal; it can never move the vault again. This is
 *          the rule that stops a leaked link stealing a vault after the real
 *          recipient has it.
 *   AV004  the signed-in account already holds content; nothing moved. Sign in
 *          with a fresh mailbox and present the link again.
 *   42501  not signed in, no such link, revoked, expired — one answer.
 *
 * The success shape is `app.adopt_person`'s: `adopted`, or `already_yours` for
 * a replayed form. Ids only; what the claimant may then read is decided by RLS
 * on the row this call has just bound.
 */
export async function claimVault(
	rpc: RecoveryRpc,
	presented: ClaimPresented
): Promise<AdoptResult> {
	const token =
		presented.kind === 'reveal' ? presented.secret : normaliseCode(presented.code);
	let raw: RawAdopt | null;
	try {
		raw = await rpc<RawAdopt | null>(
			'claim_vault',
			{ p_reveal_token: token },
			'recovery.claim.redeem'
		);
	} catch (error) {
		switch (sqlstateOf(error)) {
			case 'AV003':
				return { outcome: 'refused', reason: 'claimed_by_other' };
			case 'AV004':
				return { outcome: 'refused', reason: 'account_not_empty' };
			case '42501':
				return { outcome: 'refused', reason: 'no_such_code' };
			default:
				throw error;
		}
	}
	return toAdoptResult(raw);
}

/** Re-exported so routes need one import. */
export { mintCode, isPlausibleCode };
export type { CodeKind };
