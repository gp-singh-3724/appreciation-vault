/**
 * The recipient's signed capability: what sits in the path of `/v/<token>`.
 *
 * ── SINCE 0010, `/r/<secret>` IS NOT ONE OF THESE ─────────────────────────
 *
 * The reveal link is now a hash-stored row, `public.recipient_link`, minted
 * by `create_recipient_link` and resolved by `resolve_recipient_link`
 * (`./secret.ts`, `./resolve.ts`). That row is also the recipient's claim
 * authority for binding the vault to an account, which a signed token could
 * never safely be: a claim must be refusable one link at a time. The `reveal`
 * kind below is kept as the SHAPE of the claims `assembleReveal` consumes —
 * `resolve.ts` builds those claims from the database row — and is no longer
 * minted or accepted anywhere as a path segment. Only the `vault` kind is
 * still signed: it is minted by the reveal itself, per open, for "Open your
 * vault", and the same paragraphs below still apply to it.
 *
 * ── What it is ────────────────────────────────────────────────────────────
 *
 * An HMAC-signed statement, minted by the organizer surface, that names ONE
 * recipient (`pid`), ONE vault (`vid`) and — for a reveal — ONE collection
 * (`cid`). It is signed under `AV_SESSION_KEY` through the same HKDF-derived
 * subkey machinery that guards contributor sessions and media tickets
 * (`$lib/server/crypto`), with its own purpose string so a session token can
 * never be presented as a reveal token or vice versa.
 *
 * The token GRANTS NOTHING ON ITS OWN. Every claim inside it is re-verified by
 * the database on every open: `open_for_export()` (0006) refuses unless `pid`
 * owns `vid`, and `reveal/store.ts` refuses a reveal unless the collection named
 * by `cid` belongs to that vault and has actually revealed. A forged or
 * mis-bound token therefore resolves to nothing — the same nothing as a mistyped
 * one, so the page is not an oracle.
 *
 * ── Why a signed capability and not a hash-stored secret ──────────────────
 *
 * TECH.md §6 chooses hash-stored opaque secrets for CONTRIBUTOR links, because
 * those sit in WhatsApp threads for ever and a signing-key rotation would dead-
 * link all of them at once. The schema has a row for those (`collection_link`)
 * and none for a recipient's link, and the migrations are not this area's to
 * extend. Until a `recipient_link` row exists this is the honest shape: it is
 * minted server-side, verified server-side, bound to one recipient and one
 * vault, and it never carries a name or a word of a message. The cost is real
 * and is written down in docs/RELEASE.md §0: rotating `AV_SESSION_KEY` invalidates
 * every recipient link, and the organizer mints a new one from their collection
 * page. What it does NOT cost is a message — the vault is unchanged.
 *
 * ── No expiry, on purpose ─────────────────────────────────────────────────
 *
 * A reveal opened three weeks late is still a reveal, and the web vault is the
 * only way an iPhone recipient reaches their messages (TECH.md §4). A link that
 * quietly stopped working after a month would be this product's one
 * unforgivable failure wearing a different hat. Revocation, when it is needed,
 * is a key rotation.
 */

import { openTicket, signTicket } from '../crypto';

export type RecipientTokenKind = 'reveal' | 'vault';

export interface RecipientClaims {
	readonly kind: RecipientTokenKind;
	/** `collection.id`. Present on a reveal token, absent on a vault token. */
	readonly collectionId: string | null;
	/** `collection.recipient_vault_id` / `vault.id`. */
	readonly vaultId: string;
	/** `collection.recipient_person_id` / `vault.owner_person_id`. */
	readonly personId: string;
	/** Seconds since the epoch, when it was minted. Informational. */
	readonly issuedAt: number;
}

interface Wire {
	readonly v: 1;
	readonly kind: RecipientTokenKind;
	readonly cid?: string;
	readonly vid: string;
	readonly pid: string;
	readonly iat: number;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * The path segment's shape, checked before the signature is. Both halves of a
 * ticket are base64url, joined by one dot; anything else never reaches HMAC.
 */
export const TOKEN_PATTERN = /^[A-Za-z0-9_-]{16,2048}\.[A-Za-z0-9_-]{32,128}$/;

export function isWellFormedToken(token: string): boolean {
	return TOKEN_PATTERN.test(token);
}

export async function mintRecipientToken(
	sessionKey: Uint8Array,
	claims: Omit<RecipientClaims, 'issuedAt'>,
	now: () => number = () => Date.now()
): Promise<string> {
	if (!UUID.test(claims.vaultId) || !UUID.test(claims.personId)) {
		throw new Error('recipient token: vaultId and personId must be uuids');
	}
	if (claims.kind === 'reveal' && (claims.collectionId === null || !UUID.test(claims.collectionId))) {
		throw new Error('recipient token: a reveal token needs a collection id');
	}
	const wire: Wire = {
		v: 1,
		kind: claims.kind,
		...(claims.kind === 'reveal' && claims.collectionId ? { cid: claims.collectionId } : {}),
		vid: claims.vaultId,
		pid: claims.personId,
		iat: Math.floor(now() / 1000)
	};
	return signTicket(sessionKey, 'reveal.sign.v1', wire);
}

/**
 * Verify and unpack. `null` for anything that is not a correctly signed token of
 * the requested kind — forged, tampered, wrong kind and malformed are all the
 * same answer.
 */
export async function openRecipientToken(
	sessionKey: Uint8Array,
	token: string,
	kind: RecipientTokenKind
): Promise<RecipientClaims | null> {
	if (!isWellFormedToken(token)) return null;
	const payload = await openTicket(sessionKey, 'reveal.sign.v1', token);
	if (typeof payload !== 'object' || payload === null) return null;
	const wire = payload as Partial<Wire>;
	if (wire.v !== 1) return null;
	if (wire.kind !== kind) return null;
	if (typeof wire.vid !== 'string' || !UUID.test(wire.vid)) return null;
	if (typeof wire.pid !== 'string' || !UUID.test(wire.pid)) return null;
	if (typeof wire.iat !== 'number' || !Number.isFinite(wire.iat)) return null;
	if (kind === 'reveal') {
		if (typeof wire.cid !== 'string' || !UUID.test(wire.cid)) return null;
	}
	return {
		kind,
		collectionId: kind === 'reveal' ? (wire.cid as string) : null,
		vaultId: wire.vid,
		personId: wire.pid,
		issuedAt: wire.iat
	};
}
