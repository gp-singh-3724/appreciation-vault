/**
 * The token exchange. TECH.md §6:
 *
 *   "Contributor links carry an opaque secret, not a JWT. Only its hash is
 *    stored; it is exchanged server-side for a short-lived scoped token."
 *
 * ── Why not simply put a JWT in the link ──────────────────────────────────
 *
 * Because a JWT is bound to a signing secret, and a signing secret has to be
 * rotatable after any incident. Rotating it would dead-link every collection
 * sitting in every WhatsApp thread at once — breaking TECH.md §7.2's promise
 * that old links resolve forever. An opaque secret has no such coupling: the
 * database stores only its sha256, so the link is valid until somebody revokes
 * that one row.
 *
 * ── What the exchange actually buys ───────────────────────────────────────
 *
 * The contributor already holds the link secret; it is in their address bar.
 * So the exchange is not hiding anything from them. It buys four other things:
 *
 *   1. The secret stops travelling. After the exchange it is not in any request
 *      body, so it is not in a proxy log, an error report, or a retry queue.
 *   2. A write is scoped and expiring. The session names one link and one
 *      collection, is good for `SESSION_TTL_SECONDS`, and grants `submit` and
 *      `media` and nothing else.
 *   3. Revocation still bites. The sealed secret is unsealed and handed to
 *      `app.resolve_link()` on every write, so a link revoked one second after
 *      a session was minted refuses the next submission. A session is a
 *      convenience, never an authority.
 *   4. Rate limiting and idempotency get a stable per-link key that is not the
 *      secret and not derived from it.
 *
 * ── How the secret survives the round trip with no server-side store ──────
 *
 * It is sealed with AES-256-GCM under a server-only key and carried inside the
 * token. The client holds ciphertext it cannot read, bound by AAD to this
 * token's own header, so a sealed secret cannot be lifted out of one session
 * and pasted into another.
 *
 * This is stateless on purpose. The alternative — a KV or Durable Object row —
 * needs a binding in `web/wrangler.jsonc`, which this milestone does not own,
 * and would add a storage round trip to the one request a contributor waits on.
 */

import { ApiError } from './http';
import { openTicket, randomId, seal, signTicket, unseal } from './crypto';
import type { ServerConfig } from './env';

/**
 * Forty-five minutes.
 *
 * The flow is meant to take under two minutes (STRATEGY.md §4), but the person
 * doing it is on a phone: they open the link, get interrupted, come back. Too
 * short and the write fails at exactly the moment they finally finished
 * writing, which is the worst possible time to lose a message. Too long and a
 * token lifted off a shared device stays useful. Forty-five minutes is long
 * enough that expiry is rare and short enough that it is not a credential.
 *
 * When it does expire the client re-exchanges: it still has the secret in the
 * URL, so recovery is silent and the draft in localStorage is untouched.
 */
export const SESSION_TTL_SECONDS = 45 * 60;

/** What a session is allowed to do. There is no `read` scope: /c never reads items. */
export type SessionScope = 'submit' | 'media';

interface SessionPayload {
	readonly v: 1;
	/** Random per session. Also the AAD that binds the sealed secret to this token. */
	readonly jti: string;
	/** `collection.id`. Not a secret; safe to key limiters and log lines on. */
	readonly cid: string;
	readonly scope: readonly SessionScope[];
	/** Seconds since the epoch. */
	readonly iat: number;
	readonly exp: number;
	/** The sealed link secret: AES-GCM iv and ciphertext, base64url. */
	readonly sealed: { iv: string; ct: string };
}

export interface ContributorSession {
	readonly collectionId: string;
	/**
	 * This token's own id, minted fresh per exchange.
	 *
	 * It is what makes a session a namespace rather than just a claim about a
	 * collection. Anything keyed per-contributor — the op-id idempotency store
	 * above all — must include it: a collection has many contributors, they all
	 * choose their own op ids, and `OpId` constrains only the shape of the
	 * string, never its entropy. Two people whose client derives an op id from a
	 * timestamp or a draft id will collide, and a collision in a
	 * collection-wide namespace serves the second contributor the first one's
	 * `item_id` and `receipt_secret` while silently dropping what they wrote.
	 *
	 * Not a secret, and not derived from the link secret — it is the AAD that
	 * binds the sealed secret to this token, and it is safe to key on and to log.
	 */
	readonly jti: string;
	readonly scope: readonly SessionScope[];
	readonly expiresAt: Date;
	/**
	 * The unsealed collection link secret.
	 *
	 * NEVER log it, never return it in a response, never put it in an error.
	 * It goes to exactly one place: `p_secret` on an RPC call.
	 */
	readonly linkSecret: string;
}

function nowSeconds(): number {
	return Math.floor(Date.now() / 1000);
}

/**
 * `collection_preview()` does not return the link id — it returns the
 * collection. That is the right call for a preview (a link id would be one more
 * identifier handed to an unauthenticated caller for no reason), but the
 * limiter and the idempotency store need a stable per-link key.
 *
 * So the session is keyed on the collection id, which the preview does return.
 * Two links to the same collection therefore share a rate-limit bucket, which
 * is the behaviour you want anyway: minting a second link must not double the
 * budget for writing into one person's vault.
 */
export async function mintSession(
	config: ServerConfig,
	options: { linkSecret: string; collectionId: string }
): Promise<{ token: string; session: ContributorSession }> {
	const jti = randomId();
	const iat = nowSeconds();
	const exp = iat + SESSION_TTL_SECONDS;
	const sealed = await seal(config.sessionKey, options.linkSecret, `av.session.v1:${jti}`);

	const payload: SessionPayload = {
		v: 1,
		jti,
		cid: options.collectionId,
		scope: ['submit', 'media'],
		iat,
		exp,
		sealed
	};

	return {
		token: await signTicket(config.sessionKey, 'session.sign.v1', payload),
		session: {
			collectionId: options.collectionId,
			jti,
			scope: payload.scope,
			expiresAt: new Date(exp * 1000),
			linkSecret: options.linkSecret
		}
	};
}

function isSessionPayload(value: unknown): value is SessionPayload {
	if (typeof value !== 'object' || value === null) return false;
	const candidate = value as Record<string, unknown>;
	return (
		candidate.v === 1 &&
		typeof candidate.jti === 'string' &&
		typeof candidate.cid === 'string' &&
		Array.isArray(candidate.scope) &&
		candidate.scope.every((entry) => entry === 'submit' || entry === 'media') &&
		typeof candidate.iat === 'number' &&
		typeof candidate.exp === 'number' &&
		typeof candidate.sealed === 'object' &&
		candidate.sealed !== null &&
		typeof (candidate.sealed as Record<string, unknown>).iv === 'string' &&
		typeof (candidate.sealed as Record<string, unknown>).ct === 'string'
	);
}

/**
 * Verify signature, expiry and scope, and unseal the link secret.
 *
 * Every failure is the same `unauthorized`. A forged signature, an expired
 * token and a token for the wrong scope are indistinguishable from outside, for
 * the same reason `app.resolve_link()` collapses its four failures into one.
 */
export async function requireSession(
	config: ServerConfig,
	token: string,
	scope: SessionScope
): Promise<ContributorSession> {
	const payload = await openTicket(config.sessionKey, 'session.sign.v1', token);
	if (!isSessionPayload(payload)) throw new ApiError('unauthorized');
	if (payload.exp <= nowSeconds()) throw new ApiError('unauthorized');
	if (!payload.scope.includes(scope)) throw new ApiError('unauthorized');

	const linkSecret = await unseal(
		config.sessionKey,
		payload.sealed,
		`av.session.v1:${payload.jti}`
	);
	if (linkSecret === null) throw new ApiError('unauthorized');

	return {
		collectionId: payload.cid,
		jti: payload.jti,
		scope: payload.scope,
		expiresAt: new Date(payload.exp * 1000),
		linkSecret
	};
}
