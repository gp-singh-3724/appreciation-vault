/**
 * The payment state machine, and the non-negotiable it encodes.
 *
 * STRATEGY.md §3 — "once scheduled, the reveal fires unconditionally. A refund
 * is recoverable; a missed birthday is not."
 *
 * The tests that matter here are the ones about what CANNOT happen: nothing
 * un-pays a collection, and no arrival order of webhooks changes the outcome.
 */

import { describe, expect, it } from 'vitest';

import { money } from '../../../web/src/lib/server/payments/money';
import {
	INITIAL_FACTS,
	isUnappliedSuccess,
	schedulingUnlocked,
	transition,
	type PaymentFacts
} from '../../../web/src/lib/server/payments/state';
import type {
	NormalizedEvent,
	PaymentEventKind
} from '../../../web/src/lib/server/payments/provider';

const COLLECTION = '4f1c6d2a-8b3e-4c17-9f5a-2d6e8b1c0a37';

function event(kind: PaymentEventKind, overrides: Partial<NormalizedEvent> = {}): NormalizedEvent {
	return {
		provider: 'razorpay',
		eventId: `evt_${kind}`,
		kind,
		collectionId: COLLECTION,
		providerRef: 'pay_TESTPAYMENT01',
		amount: money('INR', 49_900),
		occurredAt: new Date('2026-01-01T00:00:00Z'),
		...overrides
	};
}

function replay(events: readonly NormalizedEvent[]): PaymentFacts {
	let facts = INITIAL_FACTS;
	for (const next of events) facts = transition(facts, next).next;
	return facts;
}

/** Every ordering of a list — small n, so brute force is fine. */
function permutations<T>(items: readonly T[]): T[][] {
	if (items.length <= 1) return [[...items]];
	const out: T[][] = [];
	for (let i = 0; i < items.length; i += 1) {
		const rest = [...items.slice(0, i), ...items.slice(i + 1)];
		for (const tail of permutations(rest)) out.push([items[i] as T, ...tail]);
	}
	return out;
}

describe('the happy path', () => {
	it('a capture marks paid and unlocks scheduling', () => {
		const { next, effect } = transition(INITIAL_FACTS, event('payment_succeeded'));
		expect(next.state).toBe('paid');
		expect(schedulingUnlocked(next)).toBe(true);
		expect(effect).toEqual({
			kind: 'mark_paid',
			collectionId: COLLECTION,
			provider: 'razorpay',
			providerRef: 'pay_TESTPAYMENT01',
			amount: { currency: 'INR', minor: 49_900 }
		});
	});

	it('a second capture event is a no-op that succeeds', () => {
		const paid = transition(INITIAL_FACTS, event('payment_succeeded')).next;
		// `order.paid` after `payment.captured` — Razorpay sends both.
		const again = transition(paid, event('payment_succeeded', { eventId: 'evt_order_paid' }));
		expect(again.effect).toEqual({ kind: 'none', reason: 'already_paid' });
		expect(again.next).toEqual(paid);
	});

	it('an authorization does not unlock scheduling', () => {
		// An authorisation that never captures must not let a reveal be booked.
		const { next, effect } = transition(INITIAL_FACTS, event('payment_pending'));
		expect(schedulingUnlocked(next)).toBe(false);
		expect(effect).toEqual({ kind: 'none', reason: 'still_pending' });
	});
});

describe('paid is absorbing — the non-negotiable', () => {
	const paid = transition(INITIAL_FACTS, event('payment_succeeded')).next;

	it('a refund does not un-pay', () => {
		const { next, effect } = transition(paid, event('refunded'));
		expect(next.state).toBe('paid');
		expect(schedulingUnlocked(next)).toBe(true);
		expect(next.refundSignalled).toBe(true);
		expect(effect).toEqual({ kind: 'operator_attention', signal: 'refund_after_paid' });
	});

	it('a chargeback does not un-pay', () => {
		const { next, effect } = transition(paid, event('disputed'));
		expect(next.state).toBe('paid');
		expect(next.disputeSignalled).toBe(true);
		expect(effect).toEqual({ kind: 'operator_attention', signal: 'dispute_opened' });
	});

	it('a late-arriving failure does not un-pay', () => {
		const { next, effect } = transition(paid, event('payment_failed'));
		expect(next.state).toBe('paid');
		expect(effect).toEqual({ kind: 'operator_attention', signal: 'failure_after_paid' });
	});

	it('no event of any kind can leave the paid state', () => {
		const kinds: PaymentEventKind[] = [
			'payment_succeeded',
			'payment_failed',
			'payment_pending',
			'refunded',
			'disputed'
		];
		for (const kind of kinds) {
			expect(transition(paid, event(kind)).next.state).toBe('paid');
		}
	});

	it('no transition from any state ever emits an effect that reverses payment', () => {
		// The structural guarantee: `PaymentEffect` has no `mark_unpaid` member,
		// so the only database-touching effect in the union is `mark_paid`. This
		// asserts it dynamically too, across every state/kind pair.
		const states: PaymentFacts[] = [
			INITIAL_FACTS,
			{ ...INITIAL_FACTS, state: 'failed' },
			{ ...INITIAL_FACTS, state: 'paid' }
		];
		const kinds: PaymentEventKind[] = [
			'payment_succeeded',
			'payment_failed',
			'payment_pending',
			'refunded',
			'disputed'
		];
		for (const facts of states) {
			for (const kind of kinds) {
				const { effect } = transition(facts, event(kind));
				expect(['none', 'mark_paid', 'operator_attention']).toContain(effect.kind);
			}
		}
	});
});

describe('webhooks arrive out of order', () => {
	it('every permutation of a capture, a failure and a refund ends paid', () => {
		const stream = [event('payment_succeeded'), event('payment_failed'), event('refunded')];
		for (const ordering of permutations(stream)) {
			const facts = replay(ordering);
			expect(facts.state).toBe('paid');
			expect(schedulingUnlocked(facts)).toBe(true);
			expect(facts.refundSignalled).toBe(true);
		}
	});

	it('a refund that arrives before its payment still ends paid', () => {
		const facts = replay([event('refunded'), event('payment_succeeded')]);
		expect(facts.state).toBe('paid');
	});

	it('reports a refund with no known payment differently, for triage', () => {
		const { effect } = transition(INITIAL_FACTS, event('refunded'));
		expect(effect).toEqual({ kind: 'operator_attention', signal: 'refund_without_payment' });
	});

	it('a retry after a decline succeeds', () => {
		const facts = replay([event('payment_failed'), event('payment_succeeded')]);
		expect(facts.state).toBe('paid');
	});

	it('duplicate deliveries of every event are idempotent', () => {
		const stream = [
			event('payment_pending'),
			event('payment_succeeded'),
			event('payment_succeeded'),
			event('payment_succeeded')
		];
		expect(replay(stream)).toEqual(replay([event('payment_pending'), event('payment_succeeded')]));
	});
});

describe('refusing to guess', () => {
	it('a success with no collection id marks nothing paid, and is not silent', () => {
		// `notes` stripped, or an order created outside this product. Guessing
		// would hand a stranger a free reveal — but staying quiet about it is the
		// STRATEGY.md §3 failure through the back door: money moved, nothing
		// became schedulable, nobody was told.
		const { next, effect } = transition(
			INITIAL_FACTS,
			event('payment_succeeded', { collectionId: null })
		);
		expect(next.state).toBe('awaiting_payment');
		expect(effect).toEqual({
			kind: 'operator_attention',
			signal: 'success_without_collection'
		});
	});

	it('a success with no amount marks nothing paid, and is not silent', () => {
		// `collection_paid_shape` in 0001_schema.sql requires a currency whenever
		// paid is true, so this would be a constraint violation at 3am. The usual
		// cause is a currency money.ts does not list.
		const { next, effect } = transition(
			INITIAL_FACTS,
			event('payment_succeeded', { amount: null })
		);
		expect(next.state).toBe('awaiting_payment');
		expect(effect).toEqual({ kind: 'operator_attention', signal: 'success_without_amount' });
	});

	it('an unapplied success is never reported as a no-op', () => {
		// The regression this guards: `{kind:'none'}` here is a 200 with no signal,
		// indistinguishable in the log from the duplicate `order.paid` that follows
		// every `payment.captured`.
		for (const overrides of [{ collectionId: null }, { amount: null }] as const) {
			const { effect } = transition(INITIAL_FACTS, event('payment_succeeded', overrides));
			expect(effect.kind).toBe('operator_attention');
			expect(effect.kind === 'operator_attention' && isUnappliedSuccess(effect.signal)).toBe(true);
		}
	});

	it('an already-paid collection stays a plain no-op, signal or not', () => {
		// The other half of the property: `already_paid` is checked first, so the
		// duplicate `order.paid` that follows every `payment.captured` never raises
		// a signal. Escalating that would page somebody on every successful
		// payment, and a signal that fires constantly is not a signal.
		const paid = transition(INITIAL_FACTS, event('payment_succeeded')).next;
		for (const overrides of [{}, { amount: null }, { collectionId: null }] as const) {
			const { effect } = transition(paid, event('payment_succeeded', overrides));
			expect(effect).toEqual({ kind: 'none', reason: 'already_paid' });
		}
	});
});

describe('currency is carried through, never assumed', () => {
	it('records the currency the provider reported', () => {
		for (const [code, minor] of [
			['INR', 49_900],
			['USD', 1_080],
			['JPY', 1_500],
			['KWD', 3_000]
		] as const) {
			const { effect } = transition(
				INITIAL_FACTS,
				event('payment_succeeded', { amount: money(code, minor) })
			);
			expect(effect.kind === 'mark_paid' && effect.amount).toEqual({ currency: code, minor });
		}
	});
});
