/**
 * The reveal secret: what sits in the path of `/r/<secret>` since 0010, and
 * what a recipient presents to claim their vault.
 *
 * It is an opaque secret minted by `create_recipient_link` (0010 §5) with
 * `app.mint_secret()` — 64 lowercase hex characters, 256 bits from the
 * database's CSPRNG — and only its sha256 is stored, exactly as the
 * contributor link (`collection_link.token_hash`, TECH.md §6). It replaces
 * the HMAC-signed capability that used to live here: a hash-stored row can be
 * revoked one at a time (`revoke_recipient_link`), whereas rotating the
 * signing key dead-linked every recipient at once.
 *
 * ── Shape, never format ───────────────────────────────────────────────────
 *
 * The bounds are those of `LinkSecret` in `$lib/server/schemas.ts`, and wider
 * than what the mint produces today, for the same reason: a link already in a
 * WhatsApp thread must keep resolving after the mint format changes
 * (TECH.md §7.2). The database decides whether a secret is real, by hash.
 */

export const REVEAL_SECRET_PATTERN = /^[A-Za-z0-9_-]{32,128}$/;

export function isWellFormedRevealSecret(value: string): boolean {
	return REVEAL_SECRET_PATTERN.test(value);
}

/**
 * The secret out of whatever a person pasted into the claim form: the whole
 * link (`https://…/r/<secret>`), the path, or the bare secret. Null when it
 * is none of those — the caller then tries it as a handover code instead.
 *
 * Nothing here decides validity; a well-shaped wrong secret is refused by
 * `claim_vault` with the same answer as a revoked one (TECH.md §6).
 */
export function revealSecretFrom(input: string): string | null {
	const trimmed = input.trim();
	if (isWellFormedRevealSecret(trimmed)) return trimmed;

	const at = trimmed.indexOf('/r/');
	if (at === -1) return null;
	const rest = trimmed.slice(at + '/r/'.length);
	const end = rest.search(/[/?#\s]/);
	const candidate = end === -1 ? rest : rest.slice(0, end);
	return isWellFormedRevealSecret(candidate) ? candidate : null;
}
