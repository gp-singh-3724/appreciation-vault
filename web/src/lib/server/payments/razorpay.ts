/**
 * Razorpay — the India adapter (TECH.md §3).
 *
 * > "Razorpay integrates first — Stage 0 collections are run with people you can
 * >  actually reach, which means India. UPI is not optional there; without it,
 * >  conversion is near zero."
 *
 * So UPI is not a checkbox in a config file that someone might forget: it leads
 * `methods`, it leads `methodPreference` in the checkout handoff, and a test
 * asserts both. An organizer in Bengaluru who is shown a card form first has
 * already half-abandoned.
 *
 * ── The two signatures Razorpay uses, which are NOT the same thing ─────────
 *
 * This is the mistake worth spelling out, because both are called "the Razorpay
 * signature" and mixing them up gives you a verifier that accepts forgeries.
 *
 *  1. **The webhook signature.** Header `X-Razorpay-Signature`. Value is
 *     lowercase hex `HMAC-SHA256(raw_request_body, WEBHOOK_SECRET)`. The
 *     webhook secret is set per-webhook in the Razorpay dashboard and is NOT
 *     the API key secret. This is the one that matters: it is what makes an
 *     unauthenticated POST from the internet trustworthy enough to move money
 *     state.
 *
 *  2. **The checkout handshake signature.** Returned to the BROWSER by Checkout
 *     as `razorpay_signature`, alongside `razorpay_order_id` and
 *     `razorpay_payment_id`. Value is hex
 *     `HMAC-SHA256(order_id + "|" + payment_id, KEY_SECRET)` — a different
 *     secret and a different payload.
 *
 *     It is verified in `verifyCheckoutHandshake` because it is genuinely
 *     useful for showing the organizer a confident success screen, and it is
 *     deliberately NOT wired to `mark_collection_paid`. A browser-delivered
 *     value is a claim by the browser; the webhook is a claim by Razorpay. Only
 *     the second one is allowed to unlock scheduling — that distinction is the
 *     whole reason `mark_collection_paid` is service_role only
 *     (0005_create_collection_and_payment_acl.sql).
 */

import { money, moneyFromProvider, type CurrencyCode, type Money } from './money';
import { assertNoContentInMetadata, paymentMetadata, receiptFor } from './metadata';
import type {
	CreateOrderRequest,
	CreatedOrder,
	NormalizedEvent,
	PaymentLookup,
	PaymentLookupQuery,
	PaymentLookupResult,
	PaymentEventKind,
	PaymentMethod,
	PaymentProvider,
	RawWebhook,
	WebhookVerdict
} from './provider';
import {
	PaymentProviderError,
	unconfiguredTransport,
	type Transport
} from './transport';
import { hmacSha256Hex, isHex, SHA256_HEX_LENGTH, timingSafeEqualHex } from './verify';

export const RAZORPAY_API_BASE = 'https://api.razorpay.com/v1';

/** Header names, lowercase — `Headers.get` is case-insensitive but the constants are not decoration. */
const SIGNATURE_HEADER = 'x-razorpay-signature';
const EVENT_ID_HEADER = 'x-razorpay-event-id';

/**
 * UPI first, always. The rest of the ordering follows what actually converts in
 * India: UPI, then cards, then netbanking, then wallets.
 */
export const RAZORPAY_METHODS: readonly PaymentMethod[] = ['upi', 'card', 'netbanking', 'wallet'];

export interface RazorpayConfig {
	/** Publishable. Safe to hand the browser. `rzp_live_...` / `rzp_test_...` */
	readonly keyId: string;
	/** SECRET. Signs the checkout handshake. Never leaves the server. */
	readonly keySecret: string;
	/** SECRET, and a DIFFERENT secret. Signs webhooks. Never leaves the server. */
	readonly webhookSecret: string;
	/**
	 * Currencies this Razorpay account can actually settle. Defaults to INR
	 * alone, which is what a domestic account supports; an international account
	 * widens it through config rather than through a code change.
	 */
	readonly currencies?: readonly string[];
}

export class RazorpayAdapter implements PaymentProvider, PaymentLookup {
	readonly id = 'razorpay' as const;

	private readonly config: RazorpayConfig;
	private readonly transport: Transport;
	private readonly currencies: ReadonlySet<string>;

	constructor(config: RazorpayConfig, transport?: Transport) {
		this.config = config;
		// No transport means no credentials: every createOrder rejects with
		// PaymentProviderUnconfigured rather than inventing a response.
		this.transport = transport ?? unconfiguredTransport('razorpay');
		this.currencies = new Set(config.currencies ?? ['INR']);
	}

	supports(currency: CurrencyCode): boolean {
		return this.currencies.has(currency.toUpperCase());
	}

	/* ── orders ───────────────────────────────────────────────────────────── */

	/**
	 * POST /v1/orders. Real endpoint, real auth, real body. Behind
	 * `this.transport`, which has no credentials in this repo — see
	 * `transport.ts`.
	 */
	async createOrder(request: CreateOrderRequest): Promise<CreatedOrder> {
		if (!this.supports(request.amount.currency)) {
			throw new PaymentProviderError(0, 'currency_not_supported');
		}

		const notes = paymentMetadata(request.collectionId);
		// Outbound content guard, immediately before serialisation, so nothing can
		// be added to this object later without tripping it.
		assertNoContentInMetadata(notes);

		const body = JSON.stringify({
			amount: request.amount.minor,
			currency: request.amount.currency,
			receipt: receiptFor(request.collectionId),
			// Auto-capture. A manual-capture flow would leave an authorised-but-
			// uncaptured payment that never unlocks scheduling and that nobody
			// notices until the organizer asks why they cannot pick a date.
			payment_capture: true,
			notes
		});

		const response = await this.transport.request({
			method: 'POST',
			url: `${RAZORPAY_API_BASE}/orders`,
			headers: {
				authorization: `Basic ${basicAuth(this.config.keyId, this.config.keySecret)}`,
				'content-type': 'application/json'
			},
			body
		});

		if (response.status < 200 || response.status >= 300) {
			throw new PaymentProviderError(response.status, razorpayErrorCode(response.body));
		}

		const parsed: unknown = safeJson(response.body);
		const orderId = readString(parsed, 'id');
		if (orderId === null) throw new PaymentProviderError(response.status, 'malformed_order');

		const confirmed = readOrderAmount(parsed) ?? request.amount;

		return {
			provider: 'razorpay',
			providerOrderId: orderId,
			amount: confirmed,
			methods: RAZORPAY_METHODS,
			checkout: {
				kind: 'razorpay_checkout',
				// The PUBLISHABLE key. `keySecret` and `webhookSecret` are not in
				// this object and there is a test that asserts it.
				keyId: this.config.keyId,
				orderId,
				amountMinor: confirmed.minor,
				currency: confirmed.currency,
				methodPreference: RAZORPAY_METHODS
			}
		};
	}

	/* ── lookup (the webhook-never-arrived recovery path) ─────────────────── */

	/**
	 * GET /v1/orders?receipt=<collection uuid>, then GET the order's payments.
	 *
	 * This works with no extra schema for one reason: `receiptFor()` puts the
	 * collection UUID in `receipt`, and Razorpay indexes it. That was worth
	 * doing precisely so a lost webhook is recoverable from the collection id
	 * alone — the only identifier the database is guaranteed to still have.
	 *
	 * Two calls rather than one because an order's `status: "paid"` does not
	 * carry a payment id, and `collection.payment_ref` should hold the payment
	 * a support conversation will be about.
	 */
	async lookupPayment(query: PaymentLookupQuery): Promise<PaymentLookupResult> {
		const receipt = receiptFor(query.collectionId);
		const listed = await this.get(`${RAZORPAY_API_BASE}/orders?receipt=${encodeURIComponent(receipt)}`);
		if (listed === null) return { outcome: 'unavailable', reason: 'order_query_failed' };

		const items = property(listed, 'items');
		if (!Array.isArray(items) || items.length === 0) {
			return { outcome: 'unavailable', reason: 'no_such_order' };
		}
		const paid = items.find((item) => readString(item, 'status') === 'paid');
		if (paid === undefined) return { outcome: 'unsettled' };

		const orderId = readString(paid, 'id');
		if (orderId === null) return { outcome: 'unavailable', reason: 'malformed_order' };

		const payments = await this.get(`${RAZORPAY_API_BASE}/orders/${encodeURIComponent(orderId)}/payments`);
		const paymentItems = property(payments, 'items');
		const captured = Array.isArray(paymentItems)
			? paymentItems.find((item) => readString(item, 'status') === 'captured')
			: undefined;
		if (captured === undefined) return { outcome: 'unavailable', reason: 'no_captured_payment' };

		const providerRef = readString(captured, 'id');
		const amount = amountOf(captured) ?? amountOf(paid);
		if (providerRef === null || amount === null) {
			return { outcome: 'unavailable', reason: 'malformed_payment' };
		}
		return { outcome: 'settled', providerRef, amount };
	}

	private async get(url: string): Promise<unknown> {
		const response = await this.transport.request({
			method: 'GET',
			url,
			headers: { authorization: `Basic ${basicAuth(this.config.keyId, this.config.keySecret)}` }
		});
		if (response.status < 200 || response.status >= 300) return null;
		return safeJson(response.body);
	}

	/* ── webhooks ─────────────────────────────────────────────────────────── */

	/**
	 * `X-Razorpay-Signature` = lowercase hex HMAC-SHA256 over the RAW body,
	 * keyed by the webhook secret.
	 *
	 * Order of checks matters. The header is validated for shape before the HMAC
	 * is computed so that a garbage header cannot be used to time the
	 * comparison, and the comparison itself is constant time.
	 */
	async verifyWebhook(raw: RawWebhook): Promise<WebhookVerdict> {
		if (this.config.webhookSecret.length === 0) return { ok: false, reason: 'not_configured' };

		const header = raw.headers.get(SIGNATURE_HEADER);
		if (header === null || header.length === 0) return { ok: false, reason: 'missing_signature' };
		if (!isHex(header, SHA256_HEX_LENGTH)) return { ok: false, reason: 'malformed_signature' };

		const expected = await hmacSha256Hex(this.config.webhookSecret, raw.body);
		if (!timingSafeEqualHex(header, expected)) return { ok: false, reason: 'signature_mismatch' };
		return { ok: true };
	}

	/**
	 * The Checkout callback signature. Verified for UI confidence only — see the
	 * file header. Nothing this returns unlocks scheduling.
	 */
	async verifyCheckoutHandshake(
		orderId: string,
		paymentId: string,
		signature: string
	): Promise<boolean> {
		if (this.config.keySecret.length === 0) return false;
		if (!isHex(signature, SHA256_HEX_LENGTH)) return false;
		// The pipe is part of the signed payload, and it is the reason order and
		// payment id cannot be swapped or concatenated ambiguously.
		const expected = await hmacSha256Hex(this.config.keySecret, `${orderId}|${paymentId}`);
		return timingSafeEqualHex(signature, expected);
	}

	parseEvent(body: unknown, headers: Headers): NormalizedEvent | null {
		const event = readString(body, 'event');
		if (event === null) return null;

		const kind = RAZORPAY_EVENT_KINDS[event];
		if (kind === undefined) {
			// A valid, signed event this product does not act on —
			// `payment_link.paid`, `settlement.processed`, and so on. Returning
			// null makes the endpoint answer 200; anything else and Razorpay
			// retries it for 24 hours.
			return null;
		}

		const payment = entity(body, 'payment');
		const order = entity(body, 'order');
		const refund = entity(body, 'refund');
		const dispute = entity(body, 'dispute');

		// The reference recorded in `collection.payment_ref`. A payment id is the
		// most useful handle for a support conversation, so it wins when present.
		const providerRef =
			readString(payment, 'id') ??
			readString(order, 'id') ??
			readString(refund, 'id') ??
			readString(dispute, 'id');
		if (providerRef === null) return null;

		// `notes` ride on the order and are copied onto the payment. A dispute
		// entity carries neither, which is why every source is tried.
		const collectionId =
			noteCollectionId(payment) ?? noteCollectionId(order) ?? noteCollectionId(refund);

		return {
			provider: 'razorpay',
			eventId: eventIdFor(headers, event, providerRef),
			kind,
			collectionId,
			providerRef,
			amount: amountOf(payment) ?? amountOf(order) ?? amountOf(dispute),
			occurredAt: createdAt(body)
		};
	}
}

/* ── event mapping ─────────────────────────────────────────────────────────
 *
 * `order.paid` and `payment.captured` both mean the money moved and both are
 * delivered for the same order. That is not a problem: they carry different
 * `X-Razorpay-Event-Id` values, so both reach the state machine, and the second
 * one is a no-op because `paid` is absorbing (state.ts) and
 * `mark_collection_paid` is guarded (0004_scheduler.sql).
 *
 * `payment.authorized` is deliberately `payment_pending`. With
 * `payment_capture: true` it is followed by a capture within seconds; treating
 * it as success would let an authorisation that never captures unlock
 * scheduling.
 */
const RAZORPAY_EVENT_KINDS: Readonly<Record<string, PaymentEventKind>> = {
	'payment.captured': 'payment_succeeded',
	'order.paid': 'payment_succeeded',
	'payment.authorized': 'payment_pending',
	'payment.failed': 'payment_failed',
	'refund.created': 'refunded',
	'refund.processed': 'refunded',
	'payment.dispute.created': 'disputed',
	'payment.dispute.lost': 'disputed'
};

/* ── helpers ───────────────────────────────────────────────────────────────── */

function basicAuth(keyId: string, keySecret: string): string {
	// btoa is present in Workers and in Node 24+.
	return btoa(`${keyId}:${keySecret}`);
}

/**
 * `X-Razorpay-Event-Id` is Razorpay's own idempotency handle and is stable
 * across the retries of one event. When it is absent — an older webhook
 * configuration, or a replay tool — fall back to `${event}:${entityId}`, which
 * dedupes the case that actually matters (the same event for the same entity
 * delivered twice) without ever colliding across entities.
 */
function eventIdFor(headers: Headers, event: string, providerRef: string): string {
	const header = headers.get(EVENT_ID_HEADER);
	if (header !== null && header.length > 0 && header.length <= 128) return header;
	return `${event}:${providerRef}`;
}

function entity(body: unknown, name: string): unknown {
	const payload = property(body, 'payload');
	const holder = property(payload, name);
	return property(holder, 'entity');
}

function noteCollectionId(source: unknown): string | null {
	const notes = property(source, 'notes');
	return readString(notes, 'collection_id');
}

function amountOf(source: unknown): Money | null {
	if (source === null || typeof source !== 'object') return null;
	const record = source as Record<string, unknown>;
	const currency = record['currency'];
	const amount = record['amount'];
	if (typeof currency !== 'string') return null;
	try {
		return moneyFromProvider(currency, amount);
	} catch {
		// An unlisted currency or a fractional amount. Refusing to guess is the
		// point of money.ts; the event becomes amountless and the state machine
		// declines to mark it paid rather than writing a wrong number.
		return null;
	}
}

/** `created_at` is unix seconds. Missing or absurd values fall back to the epoch of receipt. */
function createdAt(body: unknown): Date {
	const value = property(body, 'created_at');
	if (typeof value === 'number' && Number.isFinite(value) && value > 0) {
		return new Date(value * 1000);
	}
	return new Date(0);
}

function readOrderAmount(parsed: unknown): Money | null {
	if (parsed === null || typeof parsed !== 'object') return null;
	const record = parsed as Record<string, unknown>;
	const currency = record['currency'];
	const amount = record['amount'];
	if (typeof currency !== 'string' || typeof amount !== 'number') return null;
	try {
		return money(currency, amount);
	} catch {
		return null;
	}
}

/**
 * Razorpay errors are `{"error":{"code":"BAD_REQUEST_ERROR","description":...}}`.
 * Only `code` is extracted. `description` can quote the request, and although
 * this integration sends nothing but a UUID, a helper that returns a provider's
 * prose is the shape of a future TECH.md §6 violation.
 */
function razorpayErrorCode(body: string): string {
	const parsed: unknown = safeJson(body);
	const error = property(parsed, 'error');
	return readString(error, 'code') ?? 'unknown';
}

function property(source: unknown, key: string): unknown {
	if (source === null || typeof source !== 'object') return undefined;
	return (source as Record<string, unknown>)[key];
}

function readString(source: unknown, key: string): string | null {
	const value = property(source, key);
	return typeof value === 'string' && value.length > 0 ? value : null;
}

function safeJson(text: string): unknown {
	try {
		return JSON.parse(text) as unknown;
	} catch {
		return null;
	}
}
