/**
 * Paddle — the rest-of-world adapter (TECH.md §3).
 *
 * > "Paddle before public global launch. Merchant-of-record, so it absorbs
 * >  VAT/GST/sales tax worldwide. For a solo developer that burden is worth more
 * >  than the fee."
 *
 * Merchant of record changes one thing about this adapter that is easy to get
 * wrong, so it is stated up front: **we do not set the amount.** Paddle owns the
 * price (a `pri_...` in its catalogue), computes tax for the buyer's
 * jurisdiction, and tells us afterwards what was actually collected. So
 * `createOrder` sends a price id, not a number, and the `Money` that ends up in
 * `collection.amount_minor` comes from the webhook, not from our price book.
 * Sending an amount and then recording it would produce a row that disagrees
 * with the buyer's card statement everywhere VAT applies.
 *
 * ── The signature scheme ──────────────────────────────────────────────────
 *
 *   Paddle-Signature: ts=1671552777;h1=eb4d0dc8853be92b7f063b9f3ba5233…
 *
 * The signed payload is `${ts}:${rawBody}` — NOT the body alone. HMAC-SHA256,
 * lowercase hex, keyed by the notification setting's secret (`pdl_ntfset_...`),
 * which is per-destination and is not the API key.
 *
 * Including `ts` inside the MAC is what makes the timestamp trustworthy: an
 * attacker who replays a captured request cannot move `ts` without invalidating
 * `h1`. So the replay window below is a real defence rather than a decoration —
 * but it is only a defence if the timestamp is checked *after* the MAC, which
 * is the order used here.
 *
 * `h1` is versioned by Paddle. An unknown version is refused rather than
 * ignored: silently skipping a signature you do not understand is how a
 * verifier stops verifying.
 */

import { moneyFromProvider, type CurrencyCode, type Money } from './money';
import { assertNoContentInMetadata, paymentMetadata } from './metadata';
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
import { PaymentProviderError, unconfiguredTransport, type Transport } from './transport';
import { hmacSha256Hex, isHex, SHA256_HEX_LENGTH, timingSafeEqualHex } from './verify';

export const PADDLE_API_BASE = 'https://api.paddle.com';
export const PADDLE_SANDBOX_API_BASE = 'https://sandbox-api.paddle.com';

const SIGNATURE_HEADER = 'paddle-signature';

/**
 * Five minutes.
 *
 * Paddle's own guidance suggests five *seconds*, which is right for a first
 * delivery over a healthy link and wrong for everything else: Paddle retries a
 * failed notification for up to three days, and a retry that arrives while our
 * clock is thirty seconds off would be discarded as a replay. Discarding a
 * legitimate `transaction.completed` means an organizer who paid cannot
 * schedule — the exact failure STRATEGY.md §3 exists to prevent.
 *
 * Five minutes still closes the replay window that matters (a captured request
 * re-sent later by a third party) while surviving clock skew and retries. It is
 * configurable, so a deployment with tight clocks can shorten it.
 */
export const DEFAULT_TOLERANCE_SECONDS = 300;

/** Paddle-hosted checkout; the method mix is Paddle's, not ours. */
export const PADDLE_METHODS: readonly PaymentMethod[] = ['card', 'paypal', 'apple_pay'];

export interface PaddleConfig {
	/** SECRET. Bearer token for api.paddle.com. */
	readonly apiKey: string;
	/** SECRET. Notification-destination secret (`pdl_ntfset_...`). Signs webhooks. */
	readonly webhookSecret: string;
	/**
	 * Currency → catalogue price id. This IS the "price per geography" of
	 * TECH.md §3: a market is opened by adding a price in Paddle and a line
	 * here, never by multiplying a base price by an exchange rate.
	 */
	readonly priceBook: Readonly<Record<string, string>>;
	readonly sandbox?: boolean;
	readonly toleranceSeconds?: number;
}

export class PaddleAdapter implements PaymentProvider, PaymentLookup {
	readonly id = 'paddle' as const;

	private readonly config: PaddleConfig;
	private readonly transport: Transport;
	private readonly toleranceSeconds: number;

	constructor(config: PaddleConfig, transport?: Transport) {
		this.config = config;
		this.transport = transport ?? unconfiguredTransport('paddle');
		this.toleranceSeconds = config.toleranceSeconds ?? DEFAULT_TOLERANCE_SECONDS;
	}

	supports(currency: CurrencyCode): boolean {
		return Object.prototype.hasOwnProperty.call(this.config.priceBook, currency.toUpperCase());
	}

	/* ── orders ───────────────────────────────────────────────────────────── */

	/**
	 * POST /transactions. Real endpoint, real auth, real body — behind
	 * `this.transport`, which has no credentials in this repo (`transport.ts`).
	 */
	async createOrder(request: CreateOrderRequest): Promise<CreatedOrder> {
		const currency = request.amount.currency.toUpperCase();
		const priceId = this.config.priceBook[currency];
		if (priceId === undefined) throw new PaymentProviderError(0, 'currency_not_supported');

		const customData = paymentMetadata(request.collectionId);
		assertNoContentInMetadata(customData);

		const body = JSON.stringify({
			items: [{ price_id: priceId, quantity: 1 }],
			currency_code: currency,
			// `automatic` = Paddle collects at checkout. `manual` would issue an
			// invoice with net terms, which cannot gate scheduling on any useful
			// timescale for a birthday.
			collection_mode: 'automatic',
			custom_data: customData,
			...(request.returnUrl === undefined ? {} : { checkout: { url: request.returnUrl } })
		});

		const response = await this.transport.request({
			method: 'POST',
			url: `${this.apiBase()}/transactions`,
			headers: {
				authorization: `Bearer ${this.config.apiKey}`,
				'content-type': 'application/json',
				// Pinning the API version stops a Paddle release changing payload
				// shapes under a running deployment.
				'paddle-version': '1'
			},
			body
		});

		if (response.status < 200 || response.status >= 300) {
			throw new PaymentProviderError(response.status, paddleErrorCode(response.body));
		}

		const data = property(safeJson(response.body), 'data');
		const transactionId = readString(data, 'id');
		const checkoutUrl = readString(property(data, 'checkout'), 'url');
		if (transactionId === null || checkoutUrl === null) {
			throw new PaymentProviderError(response.status, 'malformed_transaction');
		}

		return {
			provider: 'paddle',
			providerOrderId: transactionId,
			// Paddle's figure, tax included, not our price-book figure. If it has
			// not computed one yet, the request amount is carried as a placeholder
			// and the webhook corrects it — the webhook is what writes the row.
			amount: totalsAmount(property(data, 'details')) ?? request.amount,
			methods: PADDLE_METHODS,
			checkout: { kind: 'hosted_url', url: checkoutUrl }
		};
	}

	private apiBase(): string {
		return this.config.sandbox === true ? PADDLE_SANDBOX_API_BASE : PADDLE_API_BASE;
	}

	/* ── lookup (the webhook-never-arrived recovery path) ─────────────────── */

	/**
	 * GET /transactions/{id}.
	 *
	 * Unlike Razorpay there is no way to find a transaction from our own
	 * identifier: Paddle's list filters cover id, customer, status and dates —
	 * not `custom_data`. So recovery here REQUIRES the `txn_...` returned by
	 * `createOrder` to have been persisted somewhere.
	 *
	 * ── INTEGRATION POINT ────────────────────────────────────────────────────
	 * Nothing in `supabase/migrations/*` currently stores it: `collection`
	 * carries `payment_ref`, and that column is only written by
	 * `mark_collection_paid` — i.e. after the webhook this path exists to
	 * recover from. Closing the gap is one column or one small table, and it is
	 * a schema change, which is outside this area to make. Until it exists,
	 * Paddle reconciliation returns `unavailable: no_transaction_id` rather than
	 * pretending to have checked.
	 */
	async lookupPayment(query: PaymentLookupQuery): Promise<PaymentLookupResult> {
		if (query.providerOrderId === null) {
			return { outcome: 'unavailable', reason: 'no_transaction_id' };
		}
		const response = await this.transport.request({
			method: 'GET',
			url: `${this.apiBase()}/transactions/${encodeURIComponent(query.providerOrderId)}`,
			headers: {
				authorization: `Bearer ${this.config.apiKey}`,
				'paddle-version': '1'
			}
		});
		if (response.status < 200 || response.status >= 300) {
			return { outcome: 'unavailable', reason: 'lookup_failed' };
		}

		const data = property(safeJson(response.body), 'data');
		const status = readString(data, 'status');
		if (status === null) return { outcome: 'unavailable', reason: 'malformed_transaction' };
		// `completed` is Paddle's terminal paid state; `paid` and `billed` are
		// earlier and do not guarantee funds were collected.
		if (status !== 'completed') return { outcome: 'unsettled' };

		const providerRef = readString(data, 'id');
		const amount = totalsAmount(property(data, 'details'));
		if (providerRef === null || amount === null) {
			return { outcome: 'unavailable', reason: 'malformed_transaction' };
		}
		return { outcome: 'settled', providerRef, amount };
	}

	/* ── webhooks ─────────────────────────────────────────────────────────── */

	async verifyWebhook(raw: RawWebhook): Promise<WebhookVerdict> {
		if (this.config.webhookSecret.length === 0) return { ok: false, reason: 'not_configured' };

		const header = raw.headers.get(SIGNATURE_HEADER);
		if (header === null || header.length === 0) return { ok: false, reason: 'missing_signature' };

		const parsed = parseSignatureHeader(header);
		if (parsed === null) return { ok: false, reason: 'malformed_signature' };

		const expected = await hmacSha256Hex(this.config.webhookSecret, `${parsed.ts}:${raw.body}`);
		if (!timingSafeEqualHex(parsed.h1, expected)) return { ok: false, reason: 'signature_mismatch' };

		// AFTER the MAC, deliberately. `ts` is inside the signed payload, so until
		// the MAC checks out the timestamp is attacker-controlled and rejecting on
		// it first would just be a cheaper oracle.
		const skewSeconds = Math.abs(raw.receivedAt.getTime() / 1000 - parsed.ts);
		if (skewSeconds > this.toleranceSeconds) {
			return { ok: false, reason: 'timestamp_out_of_tolerance' };
		}
		return { ok: true };
	}

	parseEvent(body: unknown): NormalizedEvent | null {
		const eventType = readString(body, 'event_type');
		const eventId = readString(body, 'event_id');
		if (eventType === null || eventId === null) return null;

		const data = property(body, 'data');
		const kind = kindFor(eventType, data);
		if (kind === null) return null;

		// For a transaction event the reference is the transaction; for an
		// adjustment (refund, chargeback) it is the transaction the adjustment
		// applies to, so the two sides of the same payment share a reference.
		const providerRef =
			eventType.startsWith('adjustment.')
				? (readString(data, 'transaction_id') ?? readString(data, 'id'))
				: readString(data, 'id');
		if (providerRef === null) return null;

		return {
			provider: 'paddle',
			eventId,
			kind,
			collectionId: readString(property(data, 'custom_data'), 'collection_id'),
			providerRef,
			amount: totalsAmount(property(data, 'details')) ?? totalsAmount(data),
			occurredAt: occurredAt(body)
		};
	}
}

/* ── signature header ──────────────────────────────────────────────────────
 *
 * `ts=<unix seconds>;h1=<64 hex>`. Order is not guaranteed and additional
 * key/value pairs may appear as Paddle versions the scheme, so this parses into
 * a map rather than matching a fixed string. An `h1` that is not exactly 64 hex
 * characters is malformed, not merely wrong — refusing it before the HMAC keeps
 * the shape check and the cryptographic check separate.
 */
interface ParsedSignature {
	readonly ts: number;
	readonly h1: string;
}

export function parseSignatureHeader(header: string): ParsedSignature | null {
	const fields = new Map<string, string>();
	for (const part of header.split(';')) {
		const index = part.indexOf('=');
		if (index <= 0) continue;
		const key = part.slice(0, index).trim();
		const value = part.slice(index + 1).trim();
		// First occurrence wins. A header carrying `h1=<forged>;h1=<real>` must
		// not be resolvable by choosing whichever value happens to verify.
		if (!fields.has(key)) fields.set(key, value);
	}

	const rawTs = fields.get('ts');
	const h1 = fields.get('h1');
	if (rawTs === undefined || h1 === undefined) return null;
	if (!/^\d{1,15}$/.test(rawTs)) return null;
	if (!isHex(h1, SHA256_HEX_LENGTH)) return null;
	return { ts: Number(rawTs), h1 };
}

/* ── event mapping ─────────────────────────────────────────────────────────── */

const TRANSACTION_KINDS: Readonly<Record<string, PaymentEventKind>> = {
	// Money collected. `paid` and `completed` are both delivered for the same
	// transaction; both are safe because `paid` is absorbing in state.ts.
	'transaction.paid': 'payment_succeeded',
	'transaction.completed': 'payment_succeeded',
	'transaction.payment_failed': 'payment_failed',
	'transaction.created': 'payment_pending',
	'transaction.ready': 'payment_pending',
	'transaction.billed': 'payment_pending'
};

/**
 * Adjustments carry the refund/chargeback distinction in `data.action`, not in
 * the event type, so the event type alone cannot classify them.
 */
const ADJUSTMENT_ACTIONS: Readonly<Record<string, PaymentEventKind>> = {
	refund: 'refunded',
	credit: 'refunded',
	chargeback: 'disputed',
	chargeback_warning: 'disputed'
	// `chargeback_reverse` is deliberately absent: a reversed chargeback is good
	// news that needs no state change, and mapping it to anything would raise a
	// spurious operator signal.
};

function kindFor(eventType: string, data: unknown): PaymentEventKind | null {
	const transaction = TRANSACTION_KINDS[eventType];
	if (transaction !== undefined) return transaction;
	if (eventType.startsWith('adjustment.')) {
		const action = readString(data, 'action');
		if (action === null) return null;
		return ADJUSTMENT_ACTIONS[action] ?? null;
	}
	return null;
}

/* ── helpers ───────────────────────────────────────────────────────────────── */

/**
 * The buyer-facing total, in the buyer's currency.
 *
 * `grand_total` when present (it is `total` net of credits already applied),
 * otherwise `total`. Never `payout_totals` or `adjusted_payout_totals`: those
 * are in the *vendor's* settlement currency net of Paddle's fee, and recording
 * one of them would put a number in `collection.amount_minor` that matches
 * nothing the organizer ever saw.
 */
function totalsAmount(details: unknown): Money | null {
	const totals = property(details, 'totals');
	if (totals === null || typeof totals !== 'object') return null;
	const record = totals as Record<string, unknown>;
	const currency = record['currency_code'];
	const value = record['grand_total'] ?? record['total'];
	if (typeof currency !== 'string' || value === undefined) return null;
	try {
		return moneyFromProvider(currency, value);
	} catch {
		return null;
	}
}

/** RFC 3339 in `occurred_at`. Unparseable falls back to the epoch. */
function occurredAt(body: unknown): Date {
	const value = property(body, 'occurred_at');
	if (typeof value !== 'string') return new Date(0);
	const parsed = Date.parse(value);
	return Number.isNaN(parsed) ? new Date(0) : new Date(parsed);
}

/** `{"error":{"code":"...","detail":"..."}}`. Code only — never `detail`. */
function paddleErrorCode(body: string): string {
	const error = property(safeJson(body), 'error');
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
