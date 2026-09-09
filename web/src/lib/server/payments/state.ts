/**
 * The payment state transition. One machine, both providers, no exceptions.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  STRATEGY.md §3, and the reason this file is shaped the way it is:
 *
 *   "Payment gates SCHEDULING, not firing. […] Take payment as a precondition
 *    of scheduling; once scheduled, the reveal fires unconditionally.
 *    A refund is recoverable; a missed birthday is not."
 * ══════════════════════════════════════════════════════════════════════════
 *
 * Three consequences, all of them structural rather than advisory:
 *
 * **1. There is no `mark_unpaid` effect.** Not "we choose not to emit one" —
 * the `PaymentEffect` union does not contain one, so no future edit to this
 * file can un-pay a collection without changing the type and tripping the
 * tests. `mark_collection_paid` in SQL has no un-pay path either, so the two
 * layers agree. A refund, a chargeback, a `payment.failed` that arrives after a
 * `payment.captured` — all of them raise an operator signal and leave the
 * collection paid and schedulable.
 *
 * That is not sloppiness about money. It is the trade the strategy document
 * makes explicitly: the worst case here is that someone gets their money back
 * and a birthday still happens. The alternative worst case is a recipient who
 * did nothing wrong receiving nothing on their birthday, at a moment nobody can
 * go back and fix.
 *
 * **2. Order is not assumed.** Webhooks are retried and arrive out of order —
 * Razorpay retries for up to 24 hours, Paddle for up to 3 days, and a
 * `refund.processed` can genuinely land before the `payment.captured` it
 * refunds. So no transition consults `occurredAt`, and every state is reachable
 * from every arrival order with the same end result. `transitionsAreOrderFree`
 * is asserted directly in the tests by replaying permutations.
 *
 * **3. `paid` is absorbing.** Once true, always true. Enforced here and again
 * by the `and paid is false` guard inside `public.mark_collection_paid`.
 *
 * ── What this machine is NOT ──────────────────────────────────────────────
 *
 * It is not the source of truth. `collection.paid` in Postgres is, and its
 * update is guarded, so a webhook arriving twice through two different isolates
 * is a no-op that succeeds. This machine exists to decide *whether to make the
 * call at all*, to keep both adapters honest about refunds, and to give the
 * operator signal somewhere to be produced. Losing its state loses nothing.
 */

import type { Money } from './money';
import type { NormalizedEvent, ProviderId } from './provider';

/**
 * `failed` is a real state and not merely "not paid": it is what lets the
 * organizer's screen say "that card was declined, try again" rather than
 * spinning. It is not terminal — a retry that succeeds moves it to `paid`.
 */
export type PaymentState = 'awaiting_payment' | 'failed' | 'paid';

export interface PaymentFacts {
	readonly state: PaymentState;
	/** A refund or chargeback was reported. Never changes `state`; see the header. */
	readonly refundSignalled: boolean;
	readonly disputeSignalled: boolean;
	/** The event id that moved this to `paid`, for audit. */
	readonly paidByEventId: string | null;
}

export const INITIAL_FACTS: PaymentFacts = {
	state: 'awaiting_payment',
	refundSignalled: false,
	disputeSignalled: false,
	paidByEventId: null
};

/**
 * What the caller must actually do. Note the absence of anything that reverses
 * a payment — that absence is the safety property, expressed in the type.
 */
export type PaymentEffect =
	/** Nothing to do. `reason` is a stable code for the log line, never content. */
	| { readonly kind: 'none'; readonly reason: NoOpReason }
	/**
	 * Call `public.mark_collection_paid(...)` as service_role. This is the ONLY
	 * effect that touches the database, and it is what unlocks
	 * `public.schedule_reveal`.
	 */
	| {
			readonly kind: 'mark_paid';
			readonly collectionId: string;
			readonly provider: ProviderId;
			readonly providerRef: string;
			readonly amount: Money;
	  }
	/**
	 * Something a human must look at. Deliberately not an automatic reversal:
	 * a refund on a collection whose reveal is already scheduled is a
	 * bookkeeping problem, and bookkeeping problems are solved by people, not
	 * by cancelling a birthday.
	 *
	 * It is also what a verified success we cannot apply produces. "We took the
	 * money and marked nothing paid" is not a no-op, and a `none` there would be
	 * indistinguishable in the log from the duplicate `order.paid` that follows
	 * every `payment.captured`.
	 */
	| { readonly kind: 'operator_attention'; readonly signal: OperatorSignal };

export type NoOpReason = 'already_paid' | 'still_pending' | 'failure_before_payment';

export type OperatorSignal =
	/** Money went back after we recorded a payment. */
	| 'refund_after_paid'
	/** A refund for a collection we never saw a success for. Out-of-order or foreign. */
	| 'refund_without_payment'
	| 'dispute_opened'
	/** A `failed` event after a `succeeded` one. Almost always out-of-order delivery. */
	| 'failure_after_paid'
	/**
	 * A verified success we cannot attribute: `notes`/`custom_data` carried no
	 * collection id. Somebody's money moved and no collection became payable.
	 */
	| 'success_without_collection'
	/**
	 * A verified success whose amount we cannot represent — an unlisted currency
	 * (`money.ts`) or a malformed amount. Same consequence: money moved, nothing
	 * became payable.
	 */
	| 'success_without_amount';

/**
 * Success signals that mean "the payment is real and still unapplied".
 *
 * Both are recoverable by a human: add the currency to `money.ts` and replay the
 * event from the provider dashboard, or find the collection and mark it paid.
 * The pipeline uses this list to decide NOT to remember the event id, so that
 * replay is still able to land — see step 7 in `webhook.ts`. Nothing else in the
 * machine branches on it.
 */
export const UNAPPLIED_SUCCESS_SIGNALS = [
	'success_without_collection',
	'success_without_amount'
] as const satisfies readonly OperatorSignal[];

export function isUnappliedSuccess(signal: OperatorSignal): boolean {
	return (UNAPPLIED_SUCCESS_SIGNALS as readonly OperatorSignal[]).includes(signal);
}

export interface Transition {
	readonly next: PaymentFacts;
	readonly effect: PaymentEffect;
}

export function transition(facts: PaymentFacts, event: NormalizedEvent): Transition {
	switch (event.kind) {
		case 'payment_succeeded':
			return onSucceeded(facts, event);

		case 'payment_pending':
			// Razorpay `payment.authorized` before capture, Paddle
			// `transaction.ready`. Nothing to record: money has not moved, and
			// recording it would let an authorisation that never captures unlock
			// scheduling.
			return { next: facts, effect: { kind: 'none', reason: 'still_pending' } };

		case 'payment_failed':
			if (facts.state === 'paid') {
				// A later-arriving failure for an earlier attempt, or a partial
				// capture reversal. It does NOT un-pay: see the header.
				return {
					next: facts,
					effect: { kind: 'operator_attention', signal: 'failure_after_paid' }
				};
			}
			return {
				next: { ...facts, state: 'failed' },
				effect: { kind: 'none', reason: 'failure_before_payment' }
			};

		case 'refunded':
			return {
				next: { ...facts, refundSignalled: true },
				effect: {
					kind: 'operator_attention',
					signal: facts.state === 'paid' ? 'refund_after_paid' : 'refund_without_payment'
				}
			};

		case 'disputed':
			return {
				next: { ...facts, disputeSignalled: true },
				effect: { kind: 'operator_attention', signal: 'dispute_opened' }
			};
	}
}

function onSucceeded(facts: PaymentFacts, event: NormalizedEvent): Transition {
	if (facts.state === 'paid') {
		// Idempotent by construction. A retried webhook, a duplicate delivery, or
		// a second capture event for the same order all land here.
		return { next: facts, effect: { kind: 'none', reason: 'already_paid' } };
	}
	if (event.collectionId === null) {
		// The order was created outside this product, or `notes`/`custom_data`
		// were stripped. Never guess: marking the wrong collection paid gives a
		// stranger a free reveal.
		//
		// Not a no-op. Money moved and nothing became payable, which is the
		// STRATEGY.md §3 failure — an organizer who paid and cannot schedule —
		// arriving quietly. A person has to look at it.
		return {
			next: facts,
			effect: { kind: 'operator_attention', signal: 'success_without_collection' }
		};
	}
	if (event.amount === null) {
		// `collection_paid_shape` in 0001_schema.sql requires currency to be
		// non-null whenever `paid` is true, so an amountless success cannot be
		// written. The usual cause is a currency `money.ts` does not list, and the
		// usual fix is a one-line table entry and a replay — but only if somebody
		// is told, so this is a signal and never a silent 200.
		return {
			next: facts,
			effect: { kind: 'operator_attention', signal: 'success_without_amount' }
		};
	}
	return {
		next: {
			...facts,
			state: 'paid',
			paidByEventId: event.eventId
		},
		effect: {
			kind: 'mark_paid',
			collectionId: event.collectionId,
			provider: event.provider,
			providerRef: event.providerRef,
			amount: event.amount
		}
	};
}

/**
 * True once the organizer may call `public.schedule_reveal`.
 *
 * Note what it does NOT consult: `refundSignalled`, `disputeSignalled`, or any
 * clock. And note where this function is never called: the reveal job. Payment
 * gates scheduling; the reveal itself reads none of this.
 */
export function schedulingUnlocked(facts: PaymentFacts): boolean {
	return facts.state === 'paid';
}
