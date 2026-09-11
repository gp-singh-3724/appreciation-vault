/**
 * Rate limiting on the open collection link.
 *
 * TECH.md §6 and FEATURES.md §4.6 both name this: *"write anything to this
 * person" is an abuse vector.* An unlimited endpoint here does not just cost
 * money, it lets one person fill a grieving stranger's vault.
 *
 * ── Three layers, and the authoritative one is not this file ──────────────
 *
 *   1. `collection_link.max_submissions` — a hard per-link ceiling, in the
 *      database, in the same transaction as the insert.
 *   2. `app.resolve_link()` — at most ten items per link per minute, taken
 *      under the link's row lock so it cannot be raced.
 *   3. This file — a burst limiter at the edge, keyed by client address, that
 *      stops the traffic before it reaches Postgres at all.
 *
 * Layers 1 and 2 are correct under concurrency and survive a restart. Layer 3
 * is BEST EFFORT and is honest about it: with no durable binding declared it
 * counts inside a single Workers isolate, and Cloudflare will happily give the
 * next request a different isolate. It still does the thing it is there for —
 * a script hammering one link from one address is throttled within a few
 * requests, and the volume that reaches the database drops by orders of
 * magnitude — but it is not, and is not claimed to be, a global counter.
 *
 * ── Upgrading it without touching a handler ───────────────────────────────
 *
 * If a KV namespace is ever bound as `AV_RATE_LIMIT`, `rateLimiterFor()` picks
 * it up and the limiter becomes cross-isolate. That binding lives in
 * `web/wrangler.jsonc`, which this milestone does not own, so the code detects
 * it rather than requiring it. KV is eventually consistent, so even then a
 * determined attacker gets a small burst past the limit — which is why the
 * database, not this, holds the line that matters.
 */

export interface RateLimitRule {
	/** Requests allowed inside one window. */
	readonly limit: number;
	/** Window length in seconds. */
	readonly windowSeconds: number;
}

export interface RateLimitVerdict {
	readonly allowed: boolean;
	/** Whole seconds until the window rolls. Only meaningful when refused. */
	readonly retryAfter: number;
}

export interface RateLimiter {
	consume(key: string, rule: RateLimitRule): Promise<RateLimitVerdict>;
}

/**
 * The limits.
 *
 * `session` is generous because opening a link is the normal thing to do and a
 * WhatsApp group can send twenty people at a link in the same minute, some
 * behind one carrier NAT.
 *
 * `submit` IS KEYED ON AN ADDRESS AND MUST BE SIZED LIKE ONE. It used to be 5
 * per ten minutes, justified by reasoning about a PERSON — "one contributor
 * writes one message" — which is the wrong unit for a key that is `link +
 * client address`. A collection is a 30-60-person family (zones.ts calls the
 * three-timezone family the ordinary case); at a gathering one phone gets
 * passed around the room, and a joint family behind one carrier NAT is one
 * address for everybody in it. At 5 the sixth relative was refused. The draft
 * survives the 429, so the cost is not data loss, it is abandonment — and at a
 * gathering, where the phone moves on to the next person, abandonment and data
 * loss are the same outcome.
 *
 * The authoritative caps are unchanged and are still far tighter than this
 * number in the dimension that matters: `app.resolve_link()` allows ten items
 * per LINK per minute under the row lock, and `max_submissions` defaults to 200
 * per link. This layer only has to stop a script, and 60 from one address still
 * does that by orders of magnitude.
 *
 * NO ORGANIZER EXEMPTION, ever. A privileged branch on a deliberately
 * unauthenticated surface, for the one actor nobody vets, buys nothing once the
 * number is right.
 *
 * NOTHING derived from these numbers is ever shown to a human. DESIGN.md §13
 * forbids counters in the product, and "3 of 5 submissions used" would be one.
 * A refusal renders as a sentence asking the contributor to try again shortly.
 */
export const RATE_LIMITS = {
	/** Exchanging a link secret for a session. Also the anti-scanning limit. */
	session: { limit: 30, windowSeconds: 600 },
	/** Submissions from one address — household scale, not per-person scale. */
	submit: { limit: 60, windowSeconds: 600 },
	/** Upload tickets. One per submission in practice; a retry costs one more. */
	mediaInit: { limit: 8, windowSeconds: 600 },
	/** Signed read grants. Cheap, but not free, and trivially scriptable. */
	mediaGrant: { limit: 60, windowSeconds: 600 },
	/** Author revocation by receipt. */
	receipt: { limit: 10, windowSeconds: 600 },
	/**
	 * Opening a reveal or web-vault link. Generous — a recipient re-reads, and a
	 * family may pass one phone around — but a bound on how fast one address
	 * can present tokens to the HMAC check.
	 */
	reveal: { limit: 60, windowSeconds: 600 }
} as const satisfies Record<string, RateLimitRule>;

interface Window {
	count: number;
	resetAtMs: number;
}

/**
 * Per-isolate fixed window.
 *
 * Bounded: `MAX_KEYS` entries, with expired entries swept on write. Without the
 * bound this is a memory leak that an attacker controls the size of, by varying
 * the key — which for an IP-keyed limiter means varying the source address.
 */
class MemoryRateLimiter implements RateLimiter {
	private static readonly MAX_KEYS = 10_000;
	private readonly windows = new Map<string, Window>();

	async consume(key: string, rule: RateLimitRule): Promise<RateLimitVerdict> {
		const now = Date.now();
		this.sweep(now);

		const existing = this.windows.get(key);
		if (existing === undefined || existing.resetAtMs <= now) {
			this.windows.set(key, { count: 1, resetAtMs: now + rule.windowSeconds * 1000 });
			return { allowed: true, retryAfter: 0 };
		}

		existing.count += 1;
		if (existing.count > rule.limit) {
			return {
				allowed: false,
				retryAfter: Math.max(1, Math.ceil((existing.resetAtMs - now) / 1000))
			};
		}
		return { allowed: true, retryAfter: 0 };
	}

	private sweep(now: number): void {
		if (this.windows.size < MemoryRateLimiter.MAX_KEYS) {
			// Cheap path: only sweep when it starts to matter.
			if (this.windows.size < MemoryRateLimiter.MAX_KEYS / 2) return;
		}
		for (const [key, window] of this.windows) {
			if (window.resetAtMs <= now) this.windows.delete(key);
		}
		if (this.windows.size >= MemoryRateLimiter.MAX_KEYS) {
			// Still full of live windows: drop the oldest insertions. Under this
			// condition the app is already being flooded, and forgetting a window
			// fails open for one request rather than refusing everyone.
			const excess = this.windows.size - MemoryRateLimiter.MAX_KEYS + 1;
			let dropped = 0;
			for (const key of this.windows.keys()) {
				this.windows.delete(key);
				if (++dropped >= excess) break;
			}
		}
	}
}

/** The minimum of Cloudflare's KV surface this needs. Structural, so no dependency. */
interface KVLike {
	get(key: string, type: 'text'): Promise<string | null>;
	put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>;
}

function isKVLike(value: unknown): value is KVLike {
	if (typeof value !== 'object' || value === null) return false;
	const candidate = value as Partial<KVLike>;
	return typeof candidate.get === 'function' && typeof candidate.put === 'function';
}

/**
 * Read-modify-write against KV. There is a race between the read and the write,
 * so two simultaneous requests can both see the same count. That is accepted:
 * the error is bounded by concurrency, not by attacker effort, and the database
 * caps are the ones that have to be exact.
 */
class KvRateLimiter implements RateLimiter {
	constructor(private readonly kv: KVLike) {}

	async consume(key: string, rule: RateLimitRule): Promise<RateLimitVerdict> {
		const now = Date.now();
		const bucket = Math.floor(now / (rule.windowSeconds * 1000));
		const resetAtMs = (bucket + 1) * rule.windowSeconds * 1000;
		const storageKey = `rl:${key}:${bucket}`;

		let count = 0;
		try {
			const raw = await this.kv.get(storageKey, 'text');
			count = raw === null ? 0 : Number.parseInt(raw, 10);
			if (!Number.isFinite(count) || count < 0) count = 0;
		} catch {
			// A KV outage must not take down the contributor flow. Fall through to
			// the database limits, which are still in force.
			return { allowed: true, retryAfter: 0 };
		}

		if (count >= rule.limit) {
			return { allowed: false, retryAfter: Math.max(1, Math.ceil((resetAtMs - now) / 1000)) };
		}

		try {
			await this.kv.put(storageKey, String(count + 1), {
				expirationTtl: Math.max(60, rule.windowSeconds * 2)
			});
		} catch {
			/* same reasoning as above */
		}
		return { allowed: true, retryAfter: 0 };
	}
}

const fallback = new MemoryRateLimiter();

export function rateLimiterFor(platform: { env?: Record<string, unknown> } | undefined): RateLimiter {
	const binding = platform?.env?.AV_RATE_LIMIT;
	return isKVLike(binding) ? new KvRateLimiter(binding) : fallback;
}
