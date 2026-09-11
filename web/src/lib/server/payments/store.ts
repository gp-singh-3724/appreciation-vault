/**
 * Webhook idempotency, keyed on the provider's own event id.
 *
 * ── Why an event id and not a payment id ──────────────────────────────────
 *
 * "Webhooks are retried and arrive out of order." A payment produces several
 * events — `payment.authorized`, `payment.captured`, `order.paid`, and each of
 * those possibly several times. Deduplicating on the payment id would collapse
 * genuinely different events into one and lose the later ones. Deduplicating on
 * the event id collapses exactly the retries, which is the thing that is
 * actually duplicated.
 *
 * ── Why losing this store is safe ─────────────────────────────────────────
 *
 * Because it is the *second* line of defence, not the first.
 * `public.mark_collection_paid` is a guarded transition —
 *
 *     update public.collection set paid = true, …
 *      where id = p_collection_id and paid is false;
 *
 * — so a replayed webhook that gets past this store is a no-op that succeeds,
 * exactly as TECH.md §7.1 rule 1 requires ("Idempotency comes from the guard,
 * not from the worker being careful"). This store exists to avoid the pointless
 * round trip and to keep the operator signals from a refund firing once rather
 * than six times. It is an optimisation with a safety flavour, and a KV outage
 * therefore degrades to "not seen" rather than to a 500.
 *
 * The one thing it must never do is the opposite: report an unseen event as
 * seen. That would swallow a real `payment.captured` and leave an organizer who
 * paid unable to schedule — so every read path fails toward "not seen".
 *
 * ── Storage ──────────────────────────────────────────────────────────────
 *
 * A Cloudflare KV namespace bound as `AV_PAYMENTS`; an in-isolate map otherwise.
 * The binding IS declared in `web/wrangler.jsonc` (with a placeholder id the
 * owner replaces — docs/RELEASE.md §1.5), and `bindings.test.mts` fails if a
 * binding this code reads is ever missing from that file. Detection rather than
 * a hard requirement is for `wrangler dev` without resources, the same way
 * `idempotency.ts` does it. Without the binding the dedupe is per-isolate, which
 * still catches the common case (a provider retrying within seconds onto a warm
 * connection) and the SQL guard catches the rest.
 */

import { INITIAL_FACTS, type PaymentFacts, type PaymentState } from './state';
import type { ProviderId } from './provider';

/**
 * Thirty days. Razorpay retries for 24 hours and Paddle for 3 days, so this is
 * comfortably past the last legitimate retry of any event; the extra margin is
 * for a manual replay from a provider dashboard during an incident.
 */
const EVENT_TTL_SECONDS = 30 * 24 * 3600;

/**
 * A year. Payment facts outlive the events that produced them because a refund
 * can arrive months later and must still be recognisable as "after paid" rather
 * than "we have never heard of this collection".
 */
const FACTS_TTL_SECONDS = 365 * 24 * 3600;

export interface PaymentStore {
	/** True if this exact provider event has already been applied. */
	hasSeenEvent(provider: ProviderId, eventId: string): Promise<boolean>;
	/** Called only AFTER the effect has been applied successfully. */
	recordEvent(provider: ProviderId, eventId: string): Promise<void>;
	factsFor(collectionId: string): Promise<PaymentFacts>;
	saveFacts(collectionId: string, facts: PaymentFacts): Promise<void>;
}

function eventKey(provider: ProviderId, eventId: string): string {
	return `pay:evt:${provider}:${eventId}`;
}

function factsKey(collectionId: string): string {
	return `pay:facts:${collectionId}`;
}

/* ── in-isolate ────────────────────────────────────────────────────────────── */

interface Expiring<T> {
	readonly value: T;
	readonly expiresAtMs: number;
}

export class MemoryPaymentStore implements PaymentStore {
	private static readonly MAX_KEYS = 5_000;
	private readonly entries = new Map<string, Expiring<PaymentFacts | true>>();

	async hasSeenEvent(provider: ProviderId, eventId: string): Promise<boolean> {
		return this.live(eventKey(provider, eventId)) === true;
	}

	async recordEvent(provider: ProviderId, eventId: string): Promise<void> {
		this.put(eventKey(provider, eventId), true, EVENT_TTL_SECONDS);
	}

	async factsFor(collectionId: string): Promise<PaymentFacts> {
		const found = this.live(factsKey(collectionId));
		return found === undefined || found === true ? INITIAL_FACTS : found;
	}

	async saveFacts(collectionId: string, facts: PaymentFacts): Promise<void> {
		this.put(factsKey(collectionId), facts, FACTS_TTL_SECONDS);
	}

	private live(key: string): PaymentFacts | true | undefined {
		const entry = this.entries.get(key);
		if (entry === undefined) return undefined;
		if (entry.expiresAtMs <= Date.now()) {
			this.entries.delete(key);
			return undefined;
		}
		return entry.value;
	}

	private put(key: string, value: PaymentFacts | true, ttlSeconds: number): void {
		this.sweep();
		this.entries.set(key, { value, expiresAtMs: Date.now() + ttlSeconds * 1000 });
	}

	private sweep(): void {
		if (this.entries.size < MemoryPaymentStore.MAX_KEYS) return;
		const now = Date.now();
		for (const [key, entry] of this.entries) {
			if (entry.expiresAtMs <= now) this.entries.delete(key);
		}
		while (this.entries.size >= MemoryPaymentStore.MAX_KEYS) {
			const oldest = this.entries.keys().next();
			if (oldest.done === true) break;
			this.entries.delete(oldest.value);
		}
	}
}

/* ── Cloudflare KV ─────────────────────────────────────────────────────────── */

/** The minimum of the KV surface this needs. Structural, so no dependency. */
export interface KVLike {
	get(key: string, type: 'text'): Promise<string | null>;
	put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>;
}

export function isKVLike(value: unknown): value is KVLike {
	if (typeof value !== 'object' || value === null) return false;
	const candidate = value as Partial<KVLike>;
	return typeof candidate.get === 'function' && typeof candidate.put === 'function';
}

export class KvPaymentStore implements PaymentStore {
	// An explicit field rather than a constructor parameter property: node's
	// strip-only TypeScript (`make web-test`) does not accept the latter, and
	// this module is under test.
	private readonly kv: KVLike;
	constructor(kv: KVLike) {
		this.kv = kv;
	}

	async hasSeenEvent(provider: ProviderId, eventId: string): Promise<boolean> {
		try {
			return (await this.kv.get(eventKey(provider, eventId), 'text')) !== null;
		} catch {
			// Fail toward "not seen". A duplicate call to a guarded, idempotent RPC
			// costs one round trip; a swallowed `payment.captured` costs a birthday.
			return false;
		}
	}

	async recordEvent(provider: ProviderId, eventId: string): Promise<void> {
		try {
			await this.kv.put(eventKey(provider, eventId), '1', { expirationTtl: EVENT_TTL_SECONDS });
		} catch {
			/* see hasSeenEvent */
		}
	}

	async factsFor(collectionId: string): Promise<PaymentFacts> {
		let raw: string | null;
		try {
			raw = await this.kv.get(factsKey(collectionId), 'text');
		} catch {
			return INITIAL_FACTS;
		}
		if (raw === null) return INITIAL_FACTS;
		return parseFacts(raw);
	}

	async saveFacts(collectionId: string, facts: PaymentFacts): Promise<void> {
		try {
			await this.kv.put(factsKey(collectionId), JSON.stringify(facts), {
				expirationTtl: FACTS_TTL_SECONDS
			});
		} catch {
			/* the SQL guard is the authority; losing this costs an operator signal */
		}
	}
}

const STATES: readonly PaymentState[] = ['awaiting_payment', 'failed', 'paid'];

/**
 * Parsing back out of KV is a trust boundary of its own: the value could have
 * been written by an older deploy with a different shape. Anything unrecognised
 * degrades to `INITIAL_FACTS`, which is the conservative direction — it can
 * cause one redundant, guarded `mark_collection_paid`, and cannot cause a
 * collection to be treated as paid when it is not.
 */
function parseFacts(raw: string): PaymentFacts {
	try {
		const parsed = JSON.parse(raw) as Partial<PaymentFacts>;
		const state = parsed.state;
		if (typeof state !== 'string' || !STATES.includes(state as PaymentState)) return INITIAL_FACTS;
		return {
			state: state as PaymentState,
			refundSignalled: parsed.refundSignalled === true,
			disputeSignalled: parsed.disputeSignalled === true,
			paidByEventId: typeof parsed.paidByEventId === 'string' ? parsed.paidByEventId : null
		};
	} catch {
		return INITIAL_FACTS;
	}
}

/** Picks the KV binding up if it exists, falls back to the isolate map if not. */
const fallbackStore = new MemoryPaymentStore();

export function paymentStoreFor(
	platform: { env?: Record<string, unknown> } | undefined
): PaymentStore {
	const binding = platform?.env?.['AV_PAYMENTS'];
	return isKVLike(binding) ? new KvPaymentStore(binding) : fallbackStore;
}
