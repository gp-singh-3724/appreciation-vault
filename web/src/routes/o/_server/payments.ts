/**
 * Payment — the state machine now, the provider call in M4.
 *
 * STRATEGY.md §3, as corrected: **payment gates SCHEDULING, not firing.**
 *
 *   > "If the reveal job checks `paid` when it fires, then a card that expires
 *   > between scheduling and the birthday produces a recipient who did nothing
 *   > wrong receiving nothing on their birthday — at a moment nobody can go
 *   > back and fix. Take payment as a precondition of scheduling; once
 *   > scheduled, the reveal fires unconditionally. A refund is recoverable; a
 *   > missed birthday is not."
 *
 * The database already enforces exactly that: `public.schedule_reveal()` (0004)
 * refuses with 42501 while `paid` is false, and `app.execute_reveal()` does not
 * read the payment columns at all. So the state machine is real today and only
 * the provider round trip is missing.
 *
 * THE PART THAT IS DELIBERATELY NOT HERE. `public.mark_collection_paid()` is
 * granted to `service_role` and to nobody else — "a client must not be able to
 * mark itself paid". So the transition to `paid` arrives from the Razorpay or
 * Paddle webhook through the worker, never from this browser session. Wiring a
 * client-side "I paid" button would be the single worst security decision
 * available in this flow, and it is why `PaymentPort` has no `markPaid`.
 *
 * TECH.md §2/§3: one interface, two adapters, chosen at runtime. Razorpay
 * integrates first because Stage 0 is India and UPI is not optional there;
 * Paddle is the merchant-of-record for everyone else.
 */

export type PaymentStage =
	/** Nothing owed yet — there is no reveal worth paying for until there are messages. */
	| 'not_yet'
	/** The organizer can pay; scheduling is blocked until they do. */
	| 'due'
	/** Paid. `schedule_reveal()` will now accept. */
	| 'settled'
	/** Scheduled. The reveal fires whatever happens to the card after this point. */
	| 'scheduled'
	/** Done. */
	| 'revealed';

export type PaymentProvider = 'razorpay' | 'paddle';

/**
 * India gets Razorpay, everyone else Paddle. Decided from the RECIPIENT's
 * timezone rather than the organizer's IP: an organizer in London collecting
 * for a grandmother in Chennai is the ordinary case for this product, and the
 * geography that matters for tax and for payment rails is where the money and
 * the recipient are. Revisit when the price table lands — TECH.md §3 wants
 * price per geography from the start.
 */
export function providerFor(recipientTimezone: string): PaymentProvider {
	return recipientTimezone.startsWith('Asia/Kolkata') ||
		recipientTimezone.startsWith('Asia/Calcutta')
		? 'razorpay'
		: 'paddle';
}

export interface CheckoutRequest {
	readonly collectionId: string;
	readonly provider: PaymentProvider;
	/** Where the provider sends the organizer back to. Always a path on this origin. */
	readonly returnPath: string;
}

export type CheckoutResult =
	| { readonly kind: 'redirect'; readonly url: string }
	| { readonly kind: 'not_wired'; readonly provider: PaymentProvider };

export interface PaymentPort {
	createCheckout(request: CheckoutRequest): Promise<CheckoutResult>;
}

/**
 * ===== M4 STUB — the only thing standing between this flow and taking money. =====
 *
 * Returns `not_wired` rather than throwing, so the organizer flow stays
 * navigable end to end and the screen can say, in plain words, that payment is
 * not connected yet. Replacing this with the real adapters is a self-contained
 * change: create an order/transaction with the provider, return its hosted
 * checkout URL, and let the provider's webhook call
 * `public.mark_collection_paid()` as `service_role` from the worker.
 */
export const stubPayments: PaymentPort = {
	async createCheckout(request: CheckoutRequest): Promise<CheckoutResult> {
		return { kind: 'not_wired', provider: request.provider };
	}
};

/** Where a collection sits in the payment state machine. */
export function paymentStage(input: {
	state: string;
	paid: boolean;
	hasApprovedMessages: boolean;
}): PaymentStage {
	if (input.state === 'revealed') return 'revealed';
	if (input.state === 'scheduled') return 'scheduled';
	if (input.paid) return 'settled';
	return input.hasApprovedMessages ? 'due' : 'not_yet';
}
