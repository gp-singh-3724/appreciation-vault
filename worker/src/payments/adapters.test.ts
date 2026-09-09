/**
 * Order creation, provider routing, and the things that must never leave the
 * server.
 *
 * The network call itself is behind `Transport` (see `transport.ts`), so these
 * tests supply their own and assert on the request that WOULD be sent: the URL,
 * the auth scheme, the body, and — the part that is a privacy requirement
 * rather than a correctness one — that nothing but a UUID goes with it.
 *
 * The `Transport` supplied below is a test double at the call site. It is not
 * the stub that ships: without credentials, production installs
 * `unconfiguredTransport`, which rejects. That case is tested at the bottom.
 */

import { describe, expect, it } from 'vitest';

import { money } from '../../../web/src/lib/server/payments/money';
import {
	assertNoContentInMetadata,
	PaymentMetadataError,
	paymentMetadata,
	receiptFor
} from '../../../web/src/lib/server/payments/metadata';
import { PaddleAdapter } from '../../../web/src/lib/server/payments/paddle';
import { RazorpayAdapter, RAZORPAY_METHODS } from '../../../web/src/lib/server/payments/razorpay';
import { PaymentRegistry, NoProviderForCurrency } from '../../../web/src/lib/server/payments/registry';
import {
	PaymentProviderUnconfigured,
	type Transport,
	type TransportRequest
} from '../../../web/src/lib/server/payments/transport';
import { RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, TEST_COLLECTION_ID } from './vectors';

class CapturingTransport implements Transport {
	readonly requests: TransportRequest[] = [];
	constructor(private readonly response: { status: number; body: string }) {}
	async request(input: TransportRequest) {
		this.requests.push(input);
		return this.response;
	}
	get last(): TransportRequest {
		const request = this.requests[this.requests.length - 1];
		if (request === undefined) throw new Error('no request was made');
		return request;
	}
}

const razorpayConfig = {
	keyId: RAZORPAY_KEY_ID,
	keySecret: RAZORPAY_KEY_SECRET,
	webhookSecret: 'av_test_webhook_secret'
};

const RAZORPAY_ORDER_RESPONSE = JSON.stringify({
	id: 'order_TESTORDER01',
	entity: 'order',
	amount: 49_900,
	amount_paid: 0,
	currency: 'INR',
	receipt: TEST_COLLECTION_ID,
	status: 'created'
});

const PADDLE_TXN_RESPONSE = JSON.stringify({
	data: {
		id: 'txn_01TESTTRANSACTION000000',
		status: 'ready',
		checkout: { url: 'https://pay.paddle.io/hsc_01test' },
		details: { totals: { total: '900', grand_total: '1080', currency_code: 'USD' } }
	}
});

/* ── UPI ──────────────────────────────────────────────────────────────────── */

describe('Razorpay offers UPI, first', () => {
	it('lists UPI ahead of every other method', () => {
		// TECH.md §3: "UPI is not optional there; without it, conversion is near
		// zero." A card-first checkout in India is a half-abandoned checkout.
		expect(RAZORPAY_METHODS[0]).toBe('upi');
		expect(RAZORPAY_METHODS).toContain('upi');
	});

	it('the checkout handoff preserves that order', async () => {
		const transport = new CapturingTransport({ status: 200, body: RAZORPAY_ORDER_RESPONSE });
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		const order = await adapter.createOrder({
			collectionId: TEST_COLLECTION_ID,
			amount: money('INR', 49_900)
		});

		expect(order.methods[0]).toBe('upi');
		expect(order.checkout.kind).toBe('razorpay_checkout');
		if (order.checkout.kind === 'razorpay_checkout') {
			expect(order.checkout.methodPreference[0]).toBe('upi');
		}
	});
});

/* ── the outbound request ─────────────────────────────────────────────────── */

describe('RazorpayAdapter.createOrder', () => {
	it('posts minor units and the currency to the documented endpoint', async () => {
		const transport = new CapturingTransport({ status: 200, body: RAZORPAY_ORDER_RESPONSE });
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		const order = await adapter.createOrder({
			collectionId: TEST_COLLECTION_ID,
			amount: money('INR', 49_900)
		});

		expect(transport.last.method).toBe('POST');
		expect(transport.last.url).toBe('https://api.razorpay.com/v1/orders');
		expect(transport.last.headers['authorization']).toBe(
			`Basic ${Buffer.from(`${RAZORPAY_KEY_ID}:${RAZORPAY_KEY_SECRET}`).toString('base64')}`
		);

		const body = JSON.parse(transport.last.body ?? '') as Record<string, unknown>;
		expect(body['amount']).toBe(49_900);
		expect(body['currency']).toBe('INR');
		expect(body['payment_capture']).toBe(true);
		expect(order.providerOrderId).toBe('order_TESTORDER01');
		expect(order.amount).toEqual({ currency: 'INR', minor: 49_900 });
	});

	it('sends the collection id and NOTHING else', async () => {
		// No recipient name, no occasion, no organizer email. A refund
		// conversation, a settlement report and a chargeback packet all read
		// these fields, and a surprise 40th is a secret from exactly one person.
		const transport = new CapturingTransport({ status: 200, body: RAZORPAY_ORDER_RESPONSE });
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		await adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('INR', 49_900) });

		const body = JSON.parse(transport.last.body ?? '') as Record<string, unknown>;
		expect(body['notes']).toEqual({ collection_id: TEST_COLLECTION_ID });
		expect(body['receipt']).toBe(TEST_COLLECTION_ID);
		expect(Object.keys(body).sort()).toEqual([
			'amount',
			'currency',
			'notes',
			'payment_capture',
			'receipt'
		]);
	});

	it('never puts a secret in the checkout handoff', async () => {
		// The handoff is serialised into a page the organizer's browser runs.
		const transport = new CapturingTransport({ status: 200, body: RAZORPAY_ORDER_RESPONSE });
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		const order = await adapter.createOrder({
			collectionId: TEST_COLLECTION_ID,
			amount: money('INR', 49_900)
		});

		const serialised = JSON.stringify(order.checkout);
		expect(serialised).toContain(RAZORPAY_KEY_ID);
		expect(serialised).not.toContain(RAZORPAY_KEY_SECRET);
		expect(serialised).not.toContain(razorpayConfig.webhookSecret);
	});

	it('refuses a currency the account cannot settle', async () => {
		const transport = new CapturingTransport({ status: 200, body: RAZORPAY_ORDER_RESPONSE });
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		await expect(
			adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('USD', 1_000) })
		).rejects.toThrow();
		// The refusal happens before the request, so no order is created abroad.
		expect(transport.requests).toHaveLength(0);
	});

	it('surfaces a provider error as a code, never as its prose', async () => {
		const transport = new CapturingTransport({
			status: 400,
			body: JSON.stringify({
				error: { code: 'BAD_REQUEST_ERROR', description: 'the description must not escape' }
			})
		});
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		await expect(
			adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('INR', 100) })
		).rejects.toMatchObject({ name: 'PaymentProviderError', code: 'BAD_REQUEST_ERROR' });
	});
});

describe('PaddleAdapter.createOrder', () => {
	const config = {
		apiKey: 'pdl_test_apikey',
		webhookSecret: 'pdl_ntfset_01test',
		priceBook: { USD: 'pri_01usd', EUR: 'pri_01eur' }
	};

	it('sends a price id, not an amount — Paddle owns the price', async () => {
		// Merchant of record: Paddle computes VAT/GST. Sending our own number and
		// then recording it would disagree with the buyer's card statement.
		const transport = new CapturingTransport({ status: 200, body: PADDLE_TXN_RESPONSE });
		const adapter = new PaddleAdapter(config, transport);
		const order = await adapter.createOrder({
			collectionId: TEST_COLLECTION_ID,
			amount: money('USD', 900)
		});

		expect(transport.last.url).toBe('https://api.paddle.com/transactions');
		expect(transport.last.headers['authorization']).toBe('Bearer pdl_test_apikey');

		const body = JSON.parse(transport.last.body ?? '') as Record<string, unknown>;
		expect(body['items']).toEqual([{ price_id: 'pri_01usd', quantity: 1 }]);
		expect(body['custom_data']).toEqual({ collection_id: TEST_COLLECTION_ID });
		expect(body).not.toHaveProperty('amount');

		// Paddle's grand_total (tax included), not our 900.
		expect(order.amount).toEqual({ currency: 'USD', minor: 1_080 });
		expect(order.checkout).toEqual({
			kind: 'hosted_url',
			url: 'https://pay.paddle.io/hsc_01test'
		});
	});

	it('targets sandbox when configured to', async () => {
		const transport = new CapturingTransport({ status: 200, body: PADDLE_TXN_RESPONSE });
		const adapter = new PaddleAdapter({ ...config, sandbox: true }, transport);
		await adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('USD', 900) });
		expect(transport.last.url).toBe('https://sandbox-api.paddle.com/transactions');
	});

	it('refuses a currency with no price in the book', async () => {
		const transport = new CapturingTransport({ status: 200, body: PADDLE_TXN_RESPONSE });
		const adapter = new PaddleAdapter(config, transport);
		await expect(
			adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('JPY', 1_500) })
		).rejects.toThrow();
		expect(transport.requests).toHaveLength(0);
	});
});

/* ── metadata ─────────────────────────────────────────────────────────────── */

describe('payment metadata carries no content', () => {
	it('accepts a uuid and nothing else', () => {
		expect(paymentMetadata(TEST_COLLECTION_ID)).toEqual({ collection_id: TEST_COLLECTION_ID });
		expect(() => receiptFor("Priya's 40th")).toThrow(PaymentMetadataError);
		expect(() => paymentMetadata('collection-for-amma')).toThrow(PaymentMetadataError);
	});

	it('refuses any key that is not on the allowlist', () => {
		expect(() =>
			assertNoContentInMetadata({ collection_id: TEST_COLLECTION_ID, recipient_name: 'Priya' })
		).toThrow(PaymentMetadataError);
		expect(() => assertNoContentInMetadata({ occasion: 'birthday' })).toThrow(PaymentMetadataError);
	});
});

/* ── runtime routing ──────────────────────────────────────────────────────── */

describe('provider choice is a runtime concern', () => {
	const registry = new PaymentRegistry([
		new RazorpayAdapter(razorpayConfig),
		new PaddleAdapter({
			apiKey: 'k',
			webhookSecret: 's',
			priceBook: { USD: 'pri_1', EUR: 'pri_2', GBP: 'pri_3' }
		})
	]);

	it('routes INR to Razorpay and everything else to Paddle', () => {
		expect(registry.forCurrency('INR').id).toBe('razorpay');
		expect(registry.forCurrency('USD').id).toBe('paddle');
		expect(registry.forCurrency('EUR').id).toBe('paddle');
	});

	it('routes on currency, case-insensitively', () => {
		expect(registry.forCurrency('inr').id).toBe('razorpay');
	});

	it('refuses a currency no provider can settle rather than picking one', () => {
		expect(() => registry.forCurrency('JPY')).toThrow(NoProviderForCurrency);
		expect(registry.canCharge('JPY')).toBe(false);
		expect(registry.canCharge('GBP')).toBe(true);
	});

	it('finds an adapter by id, which is how a webhook route works', () => {
		expect(registry.get('razorpay')?.id).toBe('razorpay');
		expect(registry.get('paddle')?.id).toBe('paddle');
	});
});

/* ── the stub boundary ────────────────────────────────────────────────────── */

describe('with no credentials', () => {
	it('Razorpay createOrder rejects rather than inventing an order', async () => {
		const adapter = new RazorpayAdapter(razorpayConfig);
		await expect(
			adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('INR', 49_900) })
		).rejects.toBeInstanceOf(PaymentProviderUnconfigured);
	});

	it('Paddle createOrder rejects rather than inventing a transaction', async () => {
		const adapter = new PaddleAdapter({
			apiKey: '',
			webhookSecret: '',
			priceBook: { USD: 'pri_1' }
		});
		await expect(
			adapter.createOrder({ collectionId: TEST_COLLECTION_ID, amount: money('USD', 900) })
		).rejects.toBeInstanceOf(PaymentProviderUnconfigured);
	});
});
