/**
 * ONE payment interface, TWO adapters (TECH.md §3).
 *
 * > "One payment interface, two adapters. Provider choice is a runtime concern,
 * >  not an architectural one. Write the abstraction on day one."
 *
 * Nothing above this file names Razorpay or Paddle. `registry.ts` picks an
 * adapter from a currency at request time; the webhook pipeline in `webhook.ts`
 * and the state machine in `state.ts` are provider-agnostic and shared.
 *
 * ── The three responsibilities, and why the third is NOT per-provider ──────
 *
 *   createOrder      per provider — the APIs are genuinely different, and with
 *                    a merchant of record the amount is not even ours to set.
 *   verifyWebhook    per provider — different headers, different signed
 *                    payloads, different replay rules. This is the part where a
 *                    mistake is a security hole, so it is the part with vectors.
 *   parseEvent       per provider — different JSON shapes.
 *
 *   the transition   *shared*, in `state.ts`. Once an event is normalised there
 *                    is exactly one set of rules about what may happen to a
 *                    collection's payment state, and STRATEGY.md §3 is the
 *                    reason it must not be duplicated per provider: "once
 *                    scheduled, the reveal fires unconditionally." A per-adapter
 *                    transition is two chances to get that wrong.
 *
 * ── No content, anywhere near a provider ───────────────────────────────────
 *
 * TECH.md §6 / the milestone rule: no message content in payment metadata. The
 * only thing this layer is allowed to send a payment provider about a
 * collection is its UUID. Not the recipient's name, not the occasion text, not
 * a contributor count. `assertNoContentInMetadata` in `metadata.ts` enforces
 * that on the way out, and it is called by both adapters.
 */

import type { CurrencyCode, Money } from './money';

/** The two adapters, and the two values `collection.payment_provider` allows. */
export type ProviderId = 'razorpay' | 'paddle';

/**
 * Methods a checkout may offer. `upi` is not decoration: TECH.md §3 — "UPI is
 * not optional there; without it, conversion is near zero."
 */
export type PaymentMethod = 'upi' | 'card' | 'netbanking' | 'wallet' | 'paypal' | 'apple_pay';

/* ── creating an order ─────────────────────────────────────────────────────── */

export interface CreateOrderRequest {
	/** The collection being paid for. The ONLY identifier that leaves for the provider. */
	readonly collectionId: string;
	/**
	 * What we intend to charge, in minor units.
	 *
	 * For Razorpay this is authoritative — we are the merchant, we set the
	 * amount. For Paddle it is an *expectation*: Paddle is merchant of record
	 * and computes VAT/GST itself, so the amount it confirms may legitimately
	 * differ and `CreatedOrder.amount` is the one to trust.
	 */
	readonly amount: Money;
	/** Where the browser returns after checkout. Must be an https origin we own. */
	readonly returnUrl?: string;
}

export interface CreatedOrder {
	readonly provider: ProviderId;
	/** The provider's order/transaction id — `order_...` or `txn_...`. */
	readonly providerOrderId: string;
	/** The amount the provider has agreed to collect. May differ from the request under a MoR. */
	readonly amount: Money;
	/** Ordered, most-prominent first. UPI leads for Razorpay. */
	readonly methods: readonly PaymentMethod[];
	/**
	 * Everything the browser needs to open checkout — and nothing else. Never a
	 * secret: `razorpay.keyId` is the publishable key, and Paddle hands back a
	 * hosted URL. A test asserts no secret-shaped value appears here.
	 */
	readonly checkout: CheckoutHandoff;
}

export type CheckoutHandoff =
	| {
			readonly kind: 'razorpay_checkout';
			/** Publishable key id (`rzp_live_...`). NOT the key secret. */
			readonly keyId: string;
			readonly orderId: string;
			readonly amountMinor: number;
			readonly currency: CurrencyCode;
			/** Checkout display config with UPI first. */
			readonly methodPreference: readonly PaymentMethod[];
	  }
	| {
			readonly kind: 'hosted_url';
			readonly url: string;
	  };

/* ── webhooks ──────────────────────────────────────────────────────────────── */

/**
 * A webhook exactly as it arrived. `body` is the RAW text, not a parsed object:
 * every provider signs bytes, and `JSON.stringify(JSON.parse(x))` is not `x`
 * (key order, number formatting, unicode escapes). Re-serialising before
 * verifying is the classic way to build a verifier that rejects valid requests
 * and — worse, when someone "fixes" it by loosening the check — accepts invalid
 * ones.
 */
export interface RawWebhook {
	readonly headers: Headers;
	readonly body: string;
	/** Injectable for tests; used for replay-window checks. */
	readonly receivedAt: Date;
}

export type WebhookRejection =
	| 'not_configured'
	| 'missing_signature'
	| 'malformed_signature'
	| 'signature_mismatch'
	| 'timestamp_out_of_tolerance';

export type WebhookVerdict = { readonly ok: true } | { readonly ok: false; readonly reason: WebhookRejection };

/* ── normalised events ─────────────────────────────────────────────────────── */

/**
 * What every provider event collapses to. The set is deliberately small: this
 * product takes one payment, once, per collection.
 */
export type PaymentEventKind =
	| 'payment_succeeded'
	| 'payment_failed'
	| 'payment_pending'
	| 'refunded'
	| 'disputed';

export interface NormalizedEvent {
	readonly provider: ProviderId;
	/**
	 * The provider's own event id, and the idempotency key for the whole
	 * pipeline. Webhooks are retried and arrive out of order — Razorpay retries
	 * for up to 24 hours, Paddle for up to 3 days — so "have I seen this event"
	 * has to be answerable without reference to time or order.
	 */
	readonly eventId: string;
	readonly kind: PaymentEventKind;
	/** From the order's notes / custom_data. `null` when the event is not ours. */
	readonly collectionId: string | null;
	/** The payment/transaction id to record in `collection.payment_ref`. */
	readonly providerRef: string;
	/** Absent on some failure and dispute events. */
	readonly amount: Money | null;
	/** Provider-stamped occurrence time, for logging and lateness only — never for ordering. */
	readonly occurredAt: Date;
}

/* ── looking a payment up ──────────────────────────────────────────────────
 *
 * Deliberately NOT part of `PaymentProvider`. That interface is the three
 * responsibilities TECH.md §3 asks for, and widening it would mean every future
 * adapter has to implement a recovery path before it can take a rupee.
 *
 * This is the recovery path: if every webhook delivery for a payment fails — the
 * endpoint was down for a day, a deploy broke it, Razorpay disabled it — the
 * organizer has paid and cannot schedule, and nothing in the system knows.
 * Asking the provider directly is the only way back. See
 * `worker/src/payments/reconcile.ts`.
 */

export interface PaymentLookupQuery {
	readonly collectionId: string;
	/**
	 * The provider's order/transaction id, if it was recorded when the order was
	 * created. Razorpay does not need it — our `receipt` is the collection UUID
	 * and Razorpay can be queried by receipt. Paddle has no equivalent filter, so
	 * for Paddle this is required and a `null` produces `unavailable`.
	 */
	readonly providerOrderId: string | null;
}

export type PaymentLookupResult =
	/** The provider confirms money was collected. */
	| { readonly outcome: 'settled'; readonly providerRef: string; readonly amount: Money }
	/** The provider knows the order and it is not paid. */
	| { readonly outcome: 'unsettled' }
	/** We cannot answer — no such order, or not enough information to ask. */
	| { readonly outcome: 'unavailable'; readonly reason: string };

export interface PaymentLookup {
	readonly id: ProviderId;
	lookupPayment(query: PaymentLookupQuery): Promise<PaymentLookupResult>;
}

/* ── the interface ─────────────────────────────────────────────────────────── */

export interface PaymentProvider {
	readonly id: ProviderId;

	/** Runtime routing: can this provider take money in this currency? */
	supports(currency: CurrencyCode): boolean;

	/**
	 * Reaches the provider's API. With no credentials configured this rejects
	 * with `PaymentProviderUnconfigured` — see `transport.ts`. It is the ONLY
	 * method in this interface that needs the network.
	 */
	createOrder(request: CreateOrderRequest): Promise<CreatedOrder>;

	/**
	 * Signature verification. Pure, offline, and the first thing the endpoint
	 * calls — before parsing, before logging, before any database contact.
	 */
	verifyWebhook(raw: RawWebhook): Promise<WebhookVerdict>;

	/**
	 * Normalise a VERIFIED webhook body. `null` means "a valid event of a type
	 * this product does not act on" — which must produce a 2xx, or the provider
	 * retries it forever.
	 *
	 * `headers` is a parameter because the event id is not always in the body:
	 * Razorpay puts it in `X-Razorpay-Event-Id`, Paddle puts it in `event_id`.
	 * Pretending otherwise would mean deduplicating Razorpay on something that
	 * is not actually its event identity.
	 *
	 * Throws nothing: a malformed body from a signature-verified sender is a
	 * rejection to log, not an exception to propagate.
	 */
	parseEvent(body: unknown, headers: Headers): NormalizedEvent | null;
}
