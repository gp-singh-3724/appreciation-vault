/**
 * Payment reconciliation — the recovery path for a webhook that never arrived.
 *
 * ── The failure this exists for ───────────────────────────────────────────
 *
 * The organizer paid. Razorpay sent `payment.captured`. Our endpoint was down —
 * a bad deploy, an expired secret, a Cloudflare incident — for longer than the
 * provider's retry window (Razorpay 24 hours, Paddle 3 days). The provider gives
 * up, and possibly disables the endpoint entirely.
 *
 * Nothing then knows the money moved. `collection.paid` stays false,
 * `public.schedule_reveal` keeps raising *"payment is required before a reveal
 * can be scheduled"*, and the organizer — who has a card statement proving
 * otherwise — cannot book the birthday. That is the failure STRATEGY.md §3 is
 * built to avoid, arriving through the back door.
 *
 * So: ask the provider. It is the only party that still knows.
 *
 * ── Why this is in the worker and not in a webhook ────────────────────────
 *
 * Because it is polled work with no inbound trigger, which is exactly what
 * `scheduled_jobs` and this worker are for (TECH.md §5). And because it is
 * outbound-only: it makes an authenticated GET to a provider and, at most, one
 * guarded `mark_collection_paid`. It opens no new public surface.
 *
 * ── What it deliberately does NOT do ──────────────────────────────────────
 *
 * It never schedules a reveal. Reconciling a payment restores the organizer's
 * *ability* to schedule; choosing the date stays theirs. And it never un-pays
 * anything — there is no such operation anywhere in this layer (`state.ts`).
 *
 * ── INTEGRATION POINT (deliberately not taken here) ───────────────────────
 *
 * Nothing calls this yet. The worker no longer has a per-job-type handler
 * registry: the database runs every job type it knows (0004 `app.run_job`) and
 * the worker only ticks it (`handlers.ts` -> `public.scheduler_tick`). This is
 * slow, rare work, so the fit is the nightly cron in `handlers.ts`
 * (`runNightly`), after the tick and before the keepalive. It needs one query
 * the worker does not have an RPC for yet: unpaid collections that are not
 * cancelled and whose reveal is still in the future — that query belongs in a
 * `public.*` wrapper granted to service_role, like 0007's, because schema
 * `app` is not reachable over PostgREST.
 *
 * Both halves are small. Neither is guessed at here.
 */

import type {
	PaymentLookup,
	PaymentLookupResult
} from '../../../web/src/lib/server/payments/provider';

/**
 * A collection that ought to have been paid by now. Identifiers only — no
 * recipient name, no occasion, nothing that could reach a log (TECH.md §6).
 */
export interface UnreconciledCollection {
	readonly collectionId: string;
	readonly provider: 'razorpay' | 'paddle';
	/**
	 * The `order_...` / `txn_...` from `createOrder`, if it was persisted.
	 *
	 * Razorpay does not need it: `receipt` is the collection UUID and Razorpay
	 * is queryable by receipt. Paddle does, and nothing stores it yet — see the
	 * INTEGRATION POINT note in `web/src/lib/server/payments/paddle.ts`.
	 */
	readonly providerOrderId: string | null;
}

export interface PaymentReconcilePort {
	/**
	 * Collections that are unpaid, not cancelled, and whose reveal has not
	 * passed. The reveal-date bound matters: reconciling a collection whose
	 * birthday was three months ago achieves nothing and spends a provider API
	 * call to achieve it.
	 */
	listUnreconciled(limit: number): Promise<UnreconciledCollection[]>;
	/** Calls `public.mark_collection_paid` as service_role. Guarded; safe to repeat. */
	markPaid(command: {
		readonly collectionId: string;
		readonly provider: string;
		readonly providerRef: string;
		readonly currency: string;
		readonly amountMinor: number;
	}): Promise<void>;
}

/** Scalar fields only — this is fed straight to the worker's logger. */
export type ReconcileLog = (
	event: string,
	fields: Readonly<Record<string, string | number | boolean | null>>
) => void;

export interface ReconcileDeps {
	readonly port: PaymentReconcilePort;
	/** Keyed by provider id. A provider with no credentials simply is not here. */
	readonly lookups: ReadonlyMap<string, PaymentLookup>;
	readonly log: ReconcileLog;
	readonly limit?: number;
}

export interface ReconcileSummary {
	readonly examined: number;
	readonly settled: number;
	readonly unsettled: number;
	readonly unavailable: number;
	readonly failed: number;
}

/** Twenty per run. This is rare work; a large batch means something else is wrong. */
const DEFAULT_LIMIT = 20;

export async function reconcilePayments(deps: ReconcileDeps): Promise<ReconcileSummary> {
	const candidates = await deps.port.listUnreconciled(deps.limit ?? DEFAULT_LIMIT);

	let settled = 0;
	let unsettled = 0;
	let unavailable = 0;
	let failed = 0;

	for (const candidate of candidates) {
		const lookup = deps.lookups.get(candidate.provider);
		if (lookup === undefined) {
			// No credentials for that provider in this deployment. Not an error:
			// it is the normal state of a stack with no merchant account, and the
			// stub in `transport.ts` would reject anyway.
			unavailable += 1;
			deps.log('payment.reconcile.no_adapter', {
				provider: candidate.provider,
				collection_id: candidate.collectionId
			});
			continue;
		}

		let result: PaymentLookupResult;
		try {
			result = await lookup.lookupPayment({
				collectionId: candidate.collectionId,
				providerOrderId: candidate.providerOrderId
			});
		} catch (error) {
			// Includes `PaymentProviderUnconfigured`. Never the message: a provider
			// error can echo a request.
			failed += 1;
			deps.log('payment.reconcile.lookup_failed', {
				provider: candidate.provider,
				collection_id: candidate.collectionId,
				error_code: error instanceof Error ? error.name : 'unknown'
			});
			continue;
		}

		if (result.outcome === 'unsettled') {
			// The common case by far: the organizer has not paid yet.
			unsettled += 1;
			continue;
		}
		if (result.outcome === 'unavailable') {
			unavailable += 1;
			deps.log('payment.reconcile.unavailable', {
				provider: candidate.provider,
				collection_id: candidate.collectionId,
				reason: result.reason
			});
			continue;
		}

		try {
			await deps.port.markPaid({
				collectionId: candidate.collectionId,
				provider: candidate.provider,
				providerRef: result.providerRef,
				currency: result.amount.currency,
				amountMinor: result.amount.minor
			});
		} catch (error) {
			// Left for the next run. The transition is guarded, so retrying is free.
			failed += 1;
			deps.log('payment.reconcile.mark_failed', {
				provider: candidate.provider,
				collection_id: candidate.collectionId,
				error_code: error instanceof Error ? error.name : 'unknown'
			});
			continue;
		}

		settled += 1;
		// WARN, not INFO. Every line here means a webhook was lost, which is a
		// broken integration, not routine housekeeping. Recovering silently would
		// hide the outage that caused it.
		deps.log('payment.reconcile.recovered', {
			provider: candidate.provider,
			collection_id: candidate.collectionId,
			payment_ref: result.providerRef,
			currency: result.amount.currency
		});
	}

	return { examined: candidates.length, settled, unsettled, unavailable, failed };
}
