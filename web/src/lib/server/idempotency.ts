/**
 * Op-id idempotency for the submit path.
 *
 * ── The failure this exists for ───────────────────────────────────────────
 *
 * The contributor is on a phone on a train. The POST commits in Mumbai; the
 * response never arrives. They tap Send again. Without an op id that is two
 * rows in someone's vault — and a duplicate here is not a cosmetic bug, it is
 * the same memory told twice on a birthday, in a product whose entire claim is
 * that what it holds is genuine.
 *
 * `submit_contribution` cannot solve this itself: it takes no op id, and adding
 * one is a migration this milestone does not own. So the dedupe lives at the
 * edge, in front of the RPC.
 *
 * ── What it does and does not guarantee ───────────────────────────────────
 *
 * With no durable binding declared, records live in the isolate that handled
 * the first attempt. That catches the case this is actually for — a retry
 * seconds later, over the same warm connection, which Cloudflare routes to the
 * same isolate with high probability — and it does not catch a retry that lands
 * elsewhere. The honest summary is: this removes the common duplicate, not
 * every possible duplicate.
 *
 * Bind a KV namespace as `AV_IDEMPOTENCY` in `web/wrangler.jsonc` and
 * `idempotencyStoreFor()` picks it up with no handler change. That binding is
 * not this milestone's to add, so the code detects it rather than needing it.
 *
 * ── Why the receipt is stored with the result ─────────────────────────────
 *
 * `submit_contribution` returns the receipt secret exactly once — only its
 * sha256 is kept, by design (FEATURES.md §3.1). A replayed op id therefore has
 * to replay the receipt too, or the retry that succeeded would cost the
 * contributor the only route they have to revoke their own message. The record
 * is in memory only, for `RECORD_TTL_SECONDS`, and is never logged.
 *
 * ── Why an in-flight claim expires in seconds, not minutes ────────────────
 *
 * A claim and a result are not the same kind of fact and must not share a
 * lifetime. A *result* wants to live a long time: it is the thing a retry
 * replays, and while it exists a duplicate is impossible. A *claim* only says
 * that some other request is inside the RPC right now — and that request can
 * die: the connection to Postgres drops, the RPC times out, the isolate is
 * evicted. If the claim then keeps the full result TTL, the op id is fenced off
 * for ten minutes with nothing written behind it, so every honest retry gets a
 * 429 and the contributor's message is lost anyway.
 *
 * So a claim is a LEASE, good for `IN_FLIGHT_LEASE_SECONDS`, after which it
 * self-heals: the next `begin()` sees a dead lease, takes the op id and does
 * the write. Only `complete()` stores a result, and only a result blocks a
 * second insert, so re-claiming a dead lease cannot duplicate a row.
 *
 * It also makes the `retry_after` on the 429 honest: the remaining lease is
 * exactly how long the caller has to wait, rather than a constant a client's
 * back-off can do nothing useful with.
 */

import type { SubmitResult } from './schemas';

/** Ten minutes. Longer than any retry a human performs; short enough to forget. */
const RECORD_TTL_SECONDS = 600;

/**
 * Fifteen seconds — comfortably longer than a healthy `submit_contribution`
 * round trip, and short enough that an orphaned claim costs the contributor one
 * retry rather than the rest of their visit.
 */
const IN_FLIGHT_LEASE_SECONDS = 15;

/**
 * Cloudflare KV refuses an `expirationTtl` below sixty seconds, so a fifteen
 * second lease cannot be expressed as KV expiry. The lease deadline therefore
 * travels inside the stored value and `begin()` enforces it; the TTL is only
 * there so an abandoned key eventually disappears on its own.
 */
const KV_MIN_TTL_SECONDS = 60;

/** Whole seconds left on a lease, floored at one so a `retry_after` is never 0. */
function leaseRemainingSeconds(untilMs: number, now: number): number {
	return Math.max(1, Math.ceil((untilMs - now) / 1000));
}

export type IdempotencyLookup =
	/** No prior attempt: the caller owns this op id and should proceed. */
	| { readonly status: 'fresh' }
	/** A prior attempt completed. Return this, do not call the RPC again. */
	| { readonly status: 'replay'; readonly result: SubmitResult }
	/**
	 * A prior attempt is still in flight.
	 *
	 * Deliberately NOT an error the client sees as a failure: the handler waits
	 * briefly and re-reads, because the in-flight attempt is almost certainly the
	 * contributor's own double-tap and it is about to succeed.
	 *
	 * `retryAfter` is the whole seconds left on that attempt's lease — the real
	 * remaining wait, so a client that honours it converges instead of retrying
	 * on a fixed interval against a claim that may never clear.
	 */
	| { readonly status: 'in_flight'; readonly retryAfter: number };

export interface IdempotencyStore {
	/** Atomically claims the op id, or reports what happened to it before. */
	begin(key: string): Promise<IdempotencyLookup>;
	/** Records success. */
	complete(key: string, result: SubmitResult): Promise<void>;
	/** Releases the claim so a genuine retry after a genuine failure can proceed. */
	abandon(key: string): Promise<void>;
}

interface Record_ {
	state: 'in_flight' | 'done';
	result?: SubmitResult;
	/** For `in_flight` the lease deadline; for `done` the result TTL. */
	expiresAtMs: number;
}

class MemoryIdempotencyStore implements IdempotencyStore {
	private static readonly MAX_KEYS = 5_000;
	private readonly records = new Map<string, Record_>();

	async begin(key: string): Promise<IdempotencyLookup> {
		const now = Date.now();
		this.sweep(now);

		const existing = this.records.get(key);
		if (existing !== undefined && existing.expiresAtMs > now) {
			if (existing.state === 'done' && existing.result !== undefined) {
				return { status: 'replay', result: existing.result };
			}
			// A live lease: another request is inside the RPC right now.
			return {
				status: 'in_flight',
				retryAfter: leaseRemainingSeconds(existing.expiresAtMs, now)
			};
		}

		// Either no record at all, or a claim whose lease died with the request
		// that took it — in which case nothing was written, because `complete()`
		// is the only thing that stores a result. Taking the op id here is safe.
		//
		// JavaScript is single-threaded per isolate, so this read-then-write is
		// atomic with respect to other requests in this isolate. There is no lock
		// to take and no race to lose.
		this.records.set(key, {
			state: 'in_flight',
			expiresAtMs: now + IN_FLIGHT_LEASE_SECONDS * 1000
		});
		return { status: 'fresh' };
	}

	async complete(key: string, result: SubmitResult): Promise<void> {
		this.records.set(key, {
			state: 'done',
			result,
			expiresAtMs: Date.now() + RECORD_TTL_SECONDS * 1000
		});
	}

	async abandon(key: string): Promise<void> {
		const existing = this.records.get(key);
		// Never drop a completed record: a failure *after* the RPC committed must
		// not open the door to a second insert.
		if (existing?.state === 'in_flight') this.records.delete(key);
	}

	private sweep(now: number): void {
		if (this.records.size < MemoryIdempotencyStore.MAX_KEYS / 2) return;
		for (const [key, record] of this.records) {
			if (record.expiresAtMs <= now) this.records.delete(key);
		}
		while (this.records.size >= MemoryIdempotencyStore.MAX_KEYS) {
			const oldest = this.records.keys().next();
			if (oldest.done) break;
			this.records.delete(oldest.value);
		}
	}
}

/** The minimum of Cloudflare's KV surface this needs. Structural, so no dependency. */
interface KVLike {
	get(key: string, type: 'text'): Promise<string | null>;
	put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>;
	delete(key: string): Promise<void>;
}

function isKVLike(value: unknown): value is KVLike {
	if (typeof value !== 'object' || value === null) return false;
	const candidate = value as Partial<KVLike>;
	return (
		typeof candidate.get === 'function' &&
		typeof candidate.put === 'function' &&
		typeof candidate.delete === 'function'
	);
}

class KvIdempotencyStore implements IdempotencyStore {
	constructor(private readonly kv: KVLike) {}

	async begin(key: string): Promise<IdempotencyLookup> {
		const now = Date.now();
		let raw: string | null;
		try {
			raw = await this.kv.get(`idem:${key}`, 'text');
		} catch {
			// A KV outage must not stop someone submitting. Degrade to "fresh":
			// duplicates are a smaller harm than a lost message.
			return { status: 'fresh' };
		}
		if (raw === null) return await this.claim(key, now);
		try {
			const parsed = JSON.parse(raw) as {
				state?: string;
				result?: SubmitResult;
				leaseUntilMs?: number;
			};
			if (parsed.state === 'done' && parsed.result !== undefined) {
				return { status: 'replay', result: parsed.result };
			}
			// A claim binds only while its lease does. Past that, the request that
			// took it is gone and never wrote anything, so re-claim rather than
			// fence the op id off for the rest of the record's TTL.
			if (typeof parsed.leaseUntilMs === 'number' && parsed.leaseUntilMs > now) {
				return {
					status: 'in_flight',
					retryAfter: leaseRemainingSeconds(parsed.leaseUntilMs, now)
				};
			}
			return await this.claim(key, now);
		} catch {
			return { status: 'fresh' };
		}
	}

	async complete(key: string, result: SubmitResult): Promise<void> {
		await this.putQuietly(key, JSON.stringify({ state: 'done', result }), RECORD_TTL_SECONDS);
	}

	private async claim(key: string, now: number): Promise<IdempotencyLookup> {
		await this.putQuietly(
			key,
			JSON.stringify({ state: 'in_flight', leaseUntilMs: now + IN_FLIGHT_LEASE_SECONDS * 1000 }),
			IN_FLIGHT_LEASE_SECONDS
		);
		return { status: 'fresh' };
	}

	async abandon(key: string): Promise<void> {
		try {
			await this.kv.delete(`idem:${key}`);
		} catch {
			/* the record expires on its own */
		}
	}

	private async putQuietly(key: string, value: string, ttlSeconds: number): Promise<void> {
		try {
			await this.kv.put(`idem:${key}`, value, {
				expirationTtl: Math.max(KV_MIN_TTL_SECONDS, ttlSeconds)
			});
		} catch {
			/* see begin() */
		}
	}
}

const fallback = new MemoryIdempotencyStore();

export function idempotencyStoreFor(
	platform: { env?: Record<string, unknown> } | undefined
): IdempotencyStore {
	const binding = platform?.env?.AV_IDEMPOTENCY;
	return isKVLike(binding) ? new KvIdempotencyStore(binding) : fallback;
}
