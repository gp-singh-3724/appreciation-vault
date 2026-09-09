/**
 * Reconciliation — recovering a payment whose webhook never arrived.
 *
 * The Razorpay lookup is exercised end to end against the documented
 * `GET /v1/orders?receipt=` and `GET /v1/orders/{id}/payments` responses, with
 * the network behind a test transport.
 */

import { describe, expect, it } from 'vitest';

import { PaddleAdapter } from '../../../web/src/lib/server/payments/paddle';
import { RazorpayAdapter } from '../../../web/src/lib/server/payments/razorpay';
import type { PaymentLookup } from '../../../web/src/lib/server/payments/provider';
import type { Transport, TransportRequest } from '../../../web/src/lib/server/payments/transport';
import { PaymentProviderUnconfigured } from '../../../web/src/lib/server/payments/transport';
import {
	reconcilePayments,
	type PaymentReconcilePort,
	type UnreconciledCollection
} from './reconcile';
import { RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, TEST_COLLECTION_ID } from './vectors';

/** Answers by URL prefix, so the two-call Razorpay sequence can be modelled. */
class RoutingTransport implements Transport {
	readonly urls: string[] = [];
	constructor(private readonly routes: ReadonlyArray<[string, { status: number; body: string }]>) {}
	async request(input: TransportRequest) {
		this.urls.push(input.url);
		for (const [needle, response] of this.routes) {
			if (input.url.includes(needle)) return response;
		}
		return { status: 404, body: '{}' };
	}
}

const razorpayConfig = {
	keyId: RAZORPAY_KEY_ID,
	keySecret: RAZORPAY_KEY_SECRET,
	webhookSecret: 'av_test_webhook_secret'
};

function ordersByReceipt(status: string) {
	return JSON.stringify({
		entity: 'collection',
		count: 1,
		items: [
			{
				id: 'order_TESTORDER01',
				entity: 'order',
				amount: 49_900,
				currency: 'INR',
				receipt: TEST_COLLECTION_ID,
				status
			}
		]
	});
}

const ORDER_PAYMENTS = JSON.stringify({
	entity: 'collection',
	count: 1,
	items: [
		{
			id: 'pay_TESTPAYMENT01',
			entity: 'payment',
			amount: 49_900,
			currency: 'INR',
			status: 'captured',
			method: 'upi'
		}
	]
});

class FakePort implements PaymentReconcilePort {
	readonly marked: Array<Record<string, unknown>> = [];
	constructor(
		private readonly rows: readonly UnreconciledCollection[],
		private readonly failMark = false
	) {}
	async listUnreconciled(): Promise<UnreconciledCollection[]> {
		return [...this.rows];
	}
	async markPaid(command: Record<string, unknown>): Promise<void> {
		if (this.failMark) throw new Error('postgres unreachable');
		this.marked.push(command);
	}
}

const silent = (): void => {};

function lookups(...entries: PaymentLookup[]): ReadonlyMap<string, PaymentLookup> {
	return new Map(entries.map((entry) => [entry.id, entry]));
}

/* ── the Razorpay lookup ──────────────────────────────────────────────────── */

describe('RazorpayAdapter.lookupPayment', () => {
	it('finds a paid order by the collection uuid in `receipt`', async () => {
		// Putting the collection UUID in `receipt` is what makes this recoverable
		// from the collection id alone — the only identifier the database keeps.
		const transport = new RoutingTransport([
			['/orders?receipt=', { status: 200, body: ordersByReceipt('paid') }],
			['/payments', { status: 200, body: ORDER_PAYMENTS }]
		]);
		const adapter = new RazorpayAdapter(razorpayConfig, transport);

		const result = await adapter.lookupPayment({
			collectionId: TEST_COLLECTION_ID,
			providerOrderId: null
		});

		expect(result).toEqual({
			outcome: 'settled',
			providerRef: 'pay_TESTPAYMENT01',
			amount: { currency: 'INR', minor: 49_900 }
		});
		expect(transport.urls[0]).toContain(`receipt=${TEST_COLLECTION_ID}`);
	});

	it('reports an unpaid order as unsettled, not as an error', async () => {
		const transport = new RoutingTransport([
			['/orders?receipt=', { status: 200, body: ordersByReceipt('created') }]
		]);
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		await expect(
			adapter.lookupPayment({ collectionId: TEST_COLLECTION_ID, providerOrderId: null })
		).resolves.toEqual({ outcome: 'unsettled' });
	});

	it('reports no such order as unavailable, never as settled', async () => {
		const transport = new RoutingTransport([
			['/orders?receipt=', { status: 200, body: JSON.stringify({ count: 0, items: [] }) }]
		]);
		const adapter = new RazorpayAdapter(razorpayConfig, transport);
		await expect(
			adapter.lookupPayment({ collectionId: TEST_COLLECTION_ID, providerOrderId: null })
		).resolves.toEqual({ outcome: 'unavailable', reason: 'no_such_order' });
	});
});

describe('PaddleAdapter.lookupPayment', () => {
	const config = { apiKey: 'pdl_test', webhookSecret: 's', priceBook: { USD: 'pri_1' } };

	it('confirms a completed transaction', async () => {
		const transport = new RoutingTransport([
			[
				'/transactions/',
				{
					status: 200,
					body: JSON.stringify({
						data: {
							id: 'txn_01TESTTRANSACTION000000',
							status: 'completed',
							details: { totals: { grand_total: '1080', currency_code: 'USD' } }
						}
					})
				}
			]
		]);
		const adapter = new PaddleAdapter(config, transport);
		await expect(
			adapter.lookupPayment({
				collectionId: TEST_COLLECTION_ID,
				providerOrderId: 'txn_01TESTTRANSACTION000000'
			})
		).resolves.toEqual({
			outcome: 'settled',
			providerRef: 'txn_01TESTTRANSACTION000000',
			amount: { currency: 'USD', minor: 1_080 }
		});
	});

	it('says so plainly when it has no transaction id to ask about', async () => {
		// Paddle cannot be queried by `custom_data`, and nothing in the schema
		// stores the txn id yet. Saying `unavailable` is the honest answer; a
		// `unsettled` here would look like "the organizer has not paid".
		const adapter = new PaddleAdapter(config);
		await expect(
			adapter.lookupPayment({ collectionId: TEST_COLLECTION_ID, providerOrderId: null })
		).resolves.toEqual({ outcome: 'unavailable', reason: 'no_transaction_id' });
	});
});

/* ── the job ──────────────────────────────────────────────────────────────── */

describe('reconcilePayments', () => {
	const candidate: UnreconciledCollection = {
		collectionId: TEST_COLLECTION_ID,
		provider: 'razorpay',
		providerOrderId: null
	};

	function settledAdapter(): RazorpayAdapter {
		return new RazorpayAdapter(
			razorpayConfig,
			new RoutingTransport([
				['/orders?receipt=', { status: 200, body: ordersByReceipt('paid') }],
				['/payments', { status: 200, body: ORDER_PAYMENTS }]
			])
		);
	}

	it('marks a recovered payment paid, with the provider-reported money', async () => {
		const port = new FakePort([candidate]);
		const summary = await reconcilePayments({
			port,
			lookups: lookups(settledAdapter()),
			log: silent
		});

		expect(summary).toEqual({ examined: 1, settled: 1, unsettled: 0, unavailable: 0, failed: 0 });
		expect(port.marked).toEqual([
			{
				collectionId: TEST_COLLECTION_ID,
				provider: 'razorpay',
				providerRef: 'pay_TESTPAYMENT01',
				currency: 'INR',
				amountMinor: 49_900
			}
		]);
	});

	it('leaves an unpaid collection alone', async () => {
		const port = new FakePort([candidate]);
		const adapter = new RazorpayAdapter(
			razorpayConfig,
			new RoutingTransport([['/orders?receipt=', { status: 200, body: ordersByReceipt('created') }]])
		);
		const summary = await reconcilePayments({ port, lookups: lookups(adapter), log: silent });
		expect(summary.settled).toBe(0);
		expect(summary.unsettled).toBe(1);
		expect(port.marked).toEqual([]);
	});

	it('degrades quietly when the provider has no credentials', async () => {
		// The normal state of this repo. It must not throw and must not mark
		// anything paid.
		const port = new FakePort([candidate]);
		const adapter = new RazorpayAdapter(razorpayConfig);
		const summary = await reconcilePayments({ port, lookups: lookups(adapter), log: silent });

		expect(summary.failed).toBe(1);
		expect(port.marked).toEqual([]);
		await expect(
			adapter.lookupPayment({ collectionId: TEST_COLLECTION_ID, providerOrderId: null })
		).rejects.toBeInstanceOf(PaymentProviderUnconfigured);
	});

	it('carries on after one collection fails', async () => {
		const port = new FakePort([candidate, { ...candidate, provider: 'paddle' }]);
		const summary = await reconcilePayments({
			port,
			lookups: lookups(settledAdapter()),
			log: silent
		});
		// Paddle has no adapter registered here — counted, logged, not fatal.
		expect(summary).toEqual({ examined: 2, settled: 1, unsettled: 0, unavailable: 1, failed: 0 });
	});

	it('logs identifiers only', async () => {
		const lines: Array<[string, Record<string, unknown>]> = [];
		await reconcilePayments({
			port: new FakePort([candidate]),
			lookups: lookups(settledAdapter()),
			log: (event, fields) => lines.push([event, { ...fields }])
		});

		expect(lines.map(([event]) => event)).toEqual(['payment.reconcile.recovered']);
		for (const [, fields] of lines) {
			for (const value of Object.values(fields)) {
				expect(['string', 'number', 'boolean']).toContain(typeof value);
			}
		}
	});

	it('leaves a collection for the next run when mark_collection_paid fails', async () => {
		const port = new FakePort([candidate], true);
		const summary = await reconcilePayments({
			port,
			lookups: lookups(settledAdapter()),
			log: silent
		});
		expect(summary.failed).toBe(1);
		expect(summary.settled).toBe(0);
	});
});
