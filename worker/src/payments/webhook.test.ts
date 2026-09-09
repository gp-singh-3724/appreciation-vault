/**
 * The webhook pipeline: order of operations, idempotency, and retry behaviour.
 *
 * These are the properties requirement 4 of this milestone is made of —
 * "verifies the signature BEFORE anything else, is idempotent on the provider
 * event id, and calls mark_collection_paid" — asserted against the real
 * adapters with real signatures, and a fake for the one thing that would need a
 * database.
 */

import { createHmac } from 'node:crypto';
import { describe, expect, it } from 'vitest';

import { PaddleAdapter } from '../../../web/src/lib/server/payments/paddle';
import { RazorpayAdapter } from '../../../web/src/lib/server/payments/razorpay';
import { MemoryPaymentStore } from '../../../web/src/lib/server/payments/store';
import {
	handleWebhook,
	type MarkPaidCommand,
	type WebhookDeps
} from '../../../web/src/lib/server/payments/webhook';
import type { PaymentProvider, RawWebhook } from '../../../web/src/lib/server/payments/provider';
import type { OperatorSignal } from '../../../web/src/lib/server/payments/state';
import {
	PADDLE_COMPLETED_BODY,
	PADDLE_COMPLETED_SIGNATURE,
	PADDLE_TS,
	PADDLE_WEBHOOK_SECRET,
	paddleSignatureHeader,
	RAZORPAY_CAPTURED_BODY,
	RAZORPAY_CAPTURED_SIGNATURE,
	RAZORPAY_KEY_ID,
	RAZORPAY_KEY_SECRET,
	RAZORPAY_WEBHOOK_SECRET,
	TEST_COLLECTION_ID
} from './vectors';

const razorpay = new RazorpayAdapter({
	keyId: RAZORPAY_KEY_ID,
	keySecret: RAZORPAY_KEY_SECRET,
	webhookSecret: RAZORPAY_WEBHOOK_SECRET
});

const paddle = new PaddleAdapter({
	apiKey: 'pdl_test_apikey',
	webhookSecret: PADDLE_WEBHOOK_SECRET,
	priceBook: { USD: 'pri_01test' }
});

interface Recorder {
	readonly deps: WebhookDeps;
	readonly marked: MarkPaidCommand[];
	readonly signals: OperatorSignal[];
}

function recorder(
	provider: PaymentProvider,
	options: { failMarkPaid?: boolean; store?: MemoryPaymentStore } = {}
): Recorder {
	const marked: MarkPaidCommand[] = [];
	const signals: OperatorSignal[] = [];
	return {
		marked,
		signals,
		deps: {
			provider,
			store: options.store ?? new MemoryPaymentStore(),
			async markPaid(command) {
				if (options.failMarkPaid === true) throw new Error('postgres unreachable');
				marked.push(command);
			},
			onOperatorAttention(signal) {
				signals.push(signal);
			}
		}
	};
}

function rzp(body: string, signature: string, eventId = 'evt_rzp_capture_1'): RawWebhook {
	return {
		headers: new Headers({
			'x-razorpay-signature': signature,
			'x-razorpay-event-id': eventId
		}),
		body,
		receivedAt: new Date(1767225600_000)
	};
}

const signedRazorpay = (eventId?: string): RawWebhook =>
	rzp(RAZORPAY_CAPTURED_BODY, RAZORPAY_CAPTURED_SIGNATURE, eventId);

function pdl(body: string, ts = PADDLE_TS, h1 = PADDLE_COMPLETED_SIGNATURE): RawWebhook {
	return {
		headers: new Headers({ 'paddle-signature': paddleSignatureHeader(ts, h1) }),
		body,
		receivedAt: new Date(PADDLE_TS * 1000)
	};
}

function signRazorpay(body: string): string {
	return createHmac('sha256', RAZORPAY_WEBHOOK_SECRET).update(body).digest('hex');
}

/* ── 1. signature first ────────────────────────────────────────────────────── */

describe('the signature is verified before anything else', () => {
	it('a forged body is 401 and touches nothing', async () => {
		const r = recorder(razorpay);
		const outcome = await handleWebhook(rzp(RAZORPAY_CAPTURED_BODY, 'f'.repeat(64)), r.deps);

		expect(outcome.status).toBe(401);
		expect(outcome.code).toBe('signature_invalid');
		expect(r.marked).toEqual([]);
		// Nothing about the body reaches the log fields, because the body was
		// never parsed.
		expect(outcome.fields).not.toHaveProperty('collection_id');
	});

	it('an unsigned request never reaches the parser', async () => {
		const r = recorder(razorpay);
		// Deliberately unparseable JSON with a valid-looking collection id in it.
		// A pipeline that parsed before verifying would report `malformed_body`;
		// the correct answer is 401.
		const raw: RawWebhook = {
			headers: new Headers(),
			body: `{"collection_id":"${TEST_COLLECTION_ID}" NOT JSON`,
			receivedAt: new Date()
		};
		const outcome = await handleWebhook(raw, r.deps);
		expect(outcome.status).toBe(401);
		expect(outcome.code).toBe('signature_invalid');
	});

	it('an unconfigured provider answers 503, never 200', async () => {
		// 200 would tell the provider "handled, never send it again" for a payment
		// we did nothing about. 503 makes it retry.
		const unconfigured = new RazorpayAdapter({ keyId: '', keySecret: '', webhookSecret: '' });
		const r = recorder(unconfigured);
		const outcome = await handleWebhook(signedRazorpay(), r.deps);
		expect(outcome.status).toBe(503);
		expect(r.marked).toEqual([]);
	});
});

/* ── 2. the happy path ─────────────────────────────────────────────────────── */

describe('a verified capture', () => {
	it('calls mark_collection_paid with minor units and the reported currency', async () => {
		const r = recorder(razorpay);
		const outcome = await handleWebhook(signedRazorpay(), r.deps);

		expect(outcome.status).toBe(200);
		expect(outcome.code).toBe('applied');
		expect(r.marked).toEqual([
			{
				collectionId: TEST_COLLECTION_ID,
				provider: 'razorpay',
				providerRef: 'pay_TESTPAYMENT01',
				currency: 'INR',
				amountMinor: 49_900
			}
		]);
	});

	it('works identically for Paddle, in a different currency', async () => {
		const r = recorder(paddle);
		const outcome = await handleWebhook(pdl(PADDLE_COMPLETED_BODY), r.deps);

		expect(outcome.status).toBe(200);
		expect(r.marked).toEqual([
			{
				collectionId: TEST_COLLECTION_ID,
				provider: 'paddle',
				providerRef: 'txn_01TESTTRANSACTION000000',
				// grand_total, tax included — what the buyer was actually charged.
				currency: 'USD',
				amountMinor: 1_080
			}
		]);
	});

	it('never schedules anything', () => {
		// Structural: `WebhookDeps` has exactly two capabilities, `markPaid` and
		// `onOperatorAttention`. There is no seam through which this pipeline
		// could book a reveal, which is what "payment gates scheduling" means.
		const r = recorder(razorpay);
		expect(Object.keys(r.deps).sort()).toEqual([
			'markPaid',
			'onOperatorAttention',
			'provider',
			'store'
		]);
	});
});

/* ── 3. idempotency on the provider event id ───────────────────────────────── */

describe('idempotency', () => {
	it('a redelivery of the same event id is a 200 that does nothing', async () => {
		const store = new MemoryPaymentStore();
		const r = recorder(razorpay, { store });

		const first = await handleWebhook(signedRazorpay(), r.deps);
		const second = await handleWebhook(signedRazorpay(), r.deps);

		expect(first.code).toBe('applied');
		expect(second.status).toBe(200);
		expect(second.code).toBe('replayed');
		expect(r.marked).toHaveLength(1);
	});

	it('a different event for the same payment still reaches the machine, and is a no-op', async () => {
		// Razorpay sends `payment.captured` AND `order.paid`. Deduplicating on the
		// payment id would swallow the second; deduplicating on the event id lets
		// it through, and `paid` being absorbing makes it harmless.
		const store = new MemoryPaymentStore();
		const r = recorder(razorpay, { store });

		await handleWebhook(signedRazorpay('evt_capture'), r.deps);

		const orderPaidBody = RAZORPAY_CAPTURED_BODY.replace(
			'"event":"payment.captured"',
			'"event":"order.paid"'
		);
		const second = await handleWebhook(
			rzp(orderPaidBody, signRazorpay(orderPaidBody), 'evt_order_paid'),
			r.deps
		);

		expect(second.status).toBe(200);
		expect(second.code).toBe('noop');
		expect(r.marked).toHaveLength(1);
	});

	it('does not record an event whose effect failed, so the retry can work', async () => {
		// The failure mode this prevents: a transient Postgres error, a 200 to the
		// provider, and an organizer who paid and can never schedule.
		const store = new MemoryPaymentStore();
		const failing = recorder(razorpay, { store, failMarkPaid: true });

		const first = await handleWebhook(signedRazorpay(), failing.deps);
		expect(first.status).toBe(500);
		expect(first.code).toBe('apply_failed');

		// The provider retries the same event id; this time the database is up.
		const healthy = recorder(razorpay, { store });
		const retry = await handleWebhook(signedRazorpay(), healthy.deps);
		expect(retry.status).toBe(200);
		expect(retry.code).toBe('applied');
		expect(healthy.marked).toHaveLength(1);
	});

	it('dedupe is per provider, so two providers cannot collide on an id', async () => {
		const store = new MemoryPaymentStore();
		await store.recordEvent('paddle', 'evt_rzp_capture_1');

		const r = recorder(razorpay, { store });
		const outcome = await handleWebhook(signedRazorpay('evt_rzp_capture_1'), r.deps);
		expect(outcome.code).toBe('applied');
	});
});

/* ── 4. events that must not be retried, and events that must ──────────────── */

describe('status codes as a control signal', () => {
	it('an event type we do not act on is 200', async () => {
		// `subscription.charged` — signed, valid, irrelevant. A non-2xx makes
		// Razorpay retry it for 24 hours and eventually disable the endpoint.
		const body = RAZORPAY_CAPTURED_BODY.replace(
			'"event":"payment.captured"',
			'"event":"subscription.charged"'
		);
		const r = recorder(razorpay);
		const outcome = await handleWebhook(rzp(body, signRazorpay(body), 'evt_sub'), r.deps);
		expect(outcome.status).toBe(200);
		expect(outcome.code).toBe('ignored_event_type');
		expect(r.marked).toEqual([]);
	});

	it('a signed but unparseable body is 400', async () => {
		const body = 'not json at all';
		const r = recorder(razorpay);
		const outcome = await handleWebhook(rzp(body, signRazorpay(body)), r.deps);
		expect(outcome.status).toBe(400);
		expect(outcome.code).toBe('malformed_body');
	});

	it('a database failure is 500 so the provider retries', async () => {
		const r = recorder(razorpay, { failMarkPaid: true });
		const outcome = await handleWebhook(signedRazorpay(), r.deps);
		expect(outcome.status).toBe(500);
	});
});

/* ── 5. refunds do not reverse anything ────────────────────────────────────── */

describe('a refund after payment', () => {
	it('raises an operator signal and leaves the collection paid', async () => {
		const store = new MemoryPaymentStore();
		const r = recorder(razorpay, { store });
		await handleWebhook(signedRazorpay('evt_capture'), r.deps);

		const refundBody = RAZORPAY_CAPTURED_BODY.replace(
			'"event":"payment.captured"',
			'"event":"refund.processed"'
		);
		const outcome = await handleWebhook(
			rzp(refundBody, signRazorpay(refundBody), 'evt_refund'),
			r.deps
		);

		expect(outcome.status).toBe(200);
		expect(outcome.code).toBe('operator_attention');
		expect(r.signals).toEqual(['refund_after_paid']);
		// One call, from the capture. Nothing reversed it, because there is no
		// operation that could (state.ts).
		expect(r.marked).toHaveLength(1);
		expect((await store.factsFor(TEST_COLLECTION_ID)).state).toBe('paid');
	});
});

/* ── 6. log fields carry no content ────────────────────────────────────────── */

describe('what is safe to log', () => {
	it('outcome fields are identifiers and scalars only', async () => {
		const r = recorder(razorpay);
		const outcome = await handleWebhook(signedRazorpay(), r.deps);
		for (const value of Object.values(outcome.fields)) {
			expect(['string', 'number', 'boolean', 'object']).toContain(typeof value);
			if (typeof value === 'object') expect(value).toBeNull();
		}
		expect(Object.keys(outcome.fields).sort()).toEqual([
			'collection_id',
			'effect',
			'event_id',
			'event_kind',
			'provider'
		]);
	});
});

/* ── 7. a verified payment we cannot apply is never silent ─────────────────── */

describe('a success that cannot be applied', () => {
	/** `payment.captured`, re-signed, in a currency `money.ts` does not list. */
	const UNLISTED_CURRENCY_BODY = RAZORPAY_CAPTURED_BODY.replace('"currency":"INR"', '"currency":"CNY"');
	/** `payment.captured`, re-signed, with `notes` stripped by a proxy or a hand-made order. */
	const NO_NOTES_BODY = RAZORPAY_CAPTURED_BODY.replace(
		`,"notes":{"collection_id":"${TEST_COLLECTION_ID}"}`,
		''
	);

	it('an unlisted currency raises an operator signal, not a silent 200', async () => {
		// The failure this replaces: 200, recorded as seen, `effect:"none"` at info
		// level — the organizer paid, `collection.paid` stays false, and
		// `schedule_reveal` refuses forever with nobody told. STRATEGY.md §3.
		const r = recorder(razorpay);
		const outcome = await handleWebhook(
			rzp(UNLISTED_CURRENCY_BODY, signRazorpay(UNLISTED_CURRENCY_BODY), 'evt_cny'),
			r.deps
		);

		expect(outcome.status).toBe(200); // still 200: a retry would not fix it
		expect(outcome.code).toBe('operator_attention');
		expect(r.signals).toEqual(['success_without_amount']);
		expect(r.marked).toEqual([]);
	});

	it('a payment carrying no collection id raises an operator signal', async () => {
		const r = recorder(razorpay);
		const outcome = await handleWebhook(
			rzp(NO_NOTES_BODY, signRazorpay(NO_NOTES_BODY), 'evt_no_notes'),
			r.deps
		);

		expect(outcome.code).toBe('operator_attention');
		expect(r.signals).toEqual(['success_without_collection']);
		expect(r.marked).toEqual([]);
	});

	it('is not remembered, so a dashboard replay of the fixed event still lands', async () => {
		// The provider will never redeliver — we answered 200 — so the operator
		// replaying it by hand, after adding the currency to money.ts, is the only
		// way back. A recorded event id would make that replay a `replayed` no-op
		// and lose the payment permanently.
		const store = new MemoryPaymentStore();
		const first = recorder(razorpay, { store });
		await handleWebhook(
			rzp(UNLISTED_CURRENCY_BODY, signRazorpay(UNLISTED_CURRENCY_BODY), 'evt_cny'),
			first.deps
		);
		expect(await store.hasSeenEvent('razorpay', 'evt_cny')).toBe(false);

		// Same event id, now applicable.
		const second = recorder(razorpay, { store });
		const replay = await handleWebhook(signedRazorpay('evt_cny'), second.deps);

		expect(replay.code).toBe('applied');
		expect(second.marked).toHaveLength(1);
		expect((await store.factsFor(TEST_COLLECTION_ID)).state).toBe('paid');
	});

	it('an applied payment is still remembered, so a redelivery is deduped', async () => {
		// The exception above must not become "successes are never recorded".
		const store = new MemoryPaymentStore();
		const r = recorder(razorpay, { store });
		await handleWebhook(signedRazorpay('evt_capture'), r.deps);
		expect(await store.hasSeenEvent('razorpay', 'evt_capture')).toBe(true);
	});

	it('the log can tell a lost payment from the routine duplicate', async () => {
		// Both are 200s that marked nothing paid. Before `reason`/`signal` reached
		// the fields, both logged `effect:"none"` and nothing else.
		const store = new MemoryPaymentStore();
		const r = recorder(razorpay, { store });
		await handleWebhook(signedRazorpay('evt_capture'), r.deps);

		const orderPaidBody = RAZORPAY_CAPTURED_BODY.replace(
			'"event":"payment.captured"',
			'"event":"order.paid"'
		);
		const duplicate = await handleWebhook(
			rzp(orderPaidBody, signRazorpay(orderPaidBody), 'evt_order_paid'),
			r.deps
		);

		// A fresh store, so this one is genuinely unpaid rather than a duplicate of
		// the capture above.
		const other = recorder(razorpay);
		const lost = await handleWebhook(
			rzp(UNLISTED_CURRENCY_BODY, signRazorpay(UNLISTED_CURRENCY_BODY), 'evt_cny'),
			other.deps
		);

		expect(duplicate.fields['reason']).toBe('already_paid');
		expect(lost.fields['signal']).toBe('success_without_amount');
		expect(duplicate.code).not.toBe(lost.code);
	});
});

/* ── 8. Paddle replay window at the pipeline level ─────────────────────────── */

describe('Paddle replay', () => {
	it('a captured request replayed hours later is 401', async () => {
		const r = recorder(paddle);
		const stale: RawWebhook = {
			headers: new Headers({
				'paddle-signature': paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE)
			}),
			body: PADDLE_COMPLETED_BODY,
			receivedAt: new Date((PADDLE_TS + 7200) * 1000)
		};
		const outcome = await handleWebhook(stale, r.deps);
		expect(outcome.status).toBe(401);
		expect(r.marked).toEqual([]);
	});
});
