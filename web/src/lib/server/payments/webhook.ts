/**
 * The webhook pipeline. One implementation, both providers, no framework.
 *
 * The route handlers in `web/src/routes/api/webhooks/*` do three things: read
 * the raw body, call this, and turn the outcome into a `Response`. Everything
 * that could be wrong is in here, where it can be tested without a server.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  THE ORDER OF OPERATIONS IS THE SECURITY PROPERTY
 * ══════════════════════════════════════════════════════════════════════════
 *
 *   1. verify the signature      ← before parsing, before logging, before any
 *                                  database contact, before rate limiting
 *   2. parse JSON
 *   3. normalise to an event
 *   4. dedupe on the provider event id
 *   5. run the shared state machine
 *   6. apply the effect (the ONLY database write: mark_collection_paid)
 *   7. record the event id
 *
 * Step 1 is first because this endpoint is unauthenticated and reachable by
 * anyone. Until the MAC checks out, the body is a string a stranger sent us:
 * parsing it, logging any field of it, or looking a collection id up from it
 * are all things done on behalf of an attacker. A JSON parser is a modest
 * attack surface and a log line is an injection surface, but the real reason is
 * simpler — every one of those steps is a place where a future edit could
 * accidentally act before verifying.
 *
 * Step 7 is last because recording the event id before the effect succeeds
 * would turn a transient database failure into a permanently swallowed payment:
 * the provider retries, we say "seen it", and the organizer can never schedule.
 * For the same reason it is skipped entirely for a verified success we could not
 * apply: that one is recovered by a human replaying the event, and a recorded id
 * is what would make the replay bounce off step 4.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  STATUS CODES ARE A CONTROL SIGNAL, NOT DECORATION
 * ══════════════════════════════════════════════════════════════════════════
 *
 * A provider reads the status to decide whether to retry. So:
 *
 *   200  handled, replayed, or an event type we do not act on. Any of these
 *        returning non-2xx makes the provider retry a message we will keep
 *        ignoring — Razorpay for 24h, Paddle for 3 days — and eventually
 *        disable the endpoint, which silently breaks every future payment.
 *   401  the signature did not verify. Never retried, correctly.
 *   400  verified sender, unusable body. Retrying will not fix it.
 *   500  we failed. RETRY US — this is how a transient Postgres blip recovers
 *        without human intervention.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  WHAT THIS NEVER DOES
 * ══════════════════════════════════════════════════════════════════════════
 *
 * It never schedules a reveal, and it never touches `scheduled_jobs`. Payment
 * gates scheduling; the organizer still chooses the date and calls
 * `public.schedule_reveal` themselves. And nothing downstream of a reveal ever
 * reads payment state (STRATEGY.md §3, `app.execute_reveal` in 0004).
 */

import type { NormalizedEvent, PaymentProvider, RawWebhook } from './provider';
import type { PaymentStore } from './store';
import {
	INITIAL_FACTS,
	isUnappliedSuccess,
	transition,
	type OperatorSignal,
	type PaymentEffect
} from './state';

/** What the route must do next. Deliberately transport-shaped and content-free. */
export interface WebhookOutcome {
	readonly status: 200 | 400 | 401 | 500 | 503;
	/** A stable machine code. Never a message, never anything from the body. */
	readonly code: WebhookOutcomeCode;
	/** Scalars only, safe to log (TECH.md §6). */
	readonly fields: Readonly<Record<string, string | number | boolean | null>>;
}

export type WebhookOutcomeCode =
	| 'applied'
	| 'noop'
	| 'replayed'
	| 'ignored_event_type'
	| 'operator_attention'
	| 'signature_invalid'
	| 'malformed_body'
	| 'unparseable_event'
	| 'provider_not_configured'
	| 'apply_failed';

export interface MarkPaidCommand {
	readonly collectionId: string;
	readonly provider: 'razorpay' | 'paddle';
	readonly providerRef: string;
	readonly currency: string;
	readonly amountMinor: number;
}

export interface WebhookDeps {
	readonly provider: PaymentProvider;
	readonly store: PaymentStore;
	/**
	 * Calls `public.mark_collection_paid` as service_role. Injected rather than
	 * imported so this file has no idea a database exists and the whole pipeline
	 * is testable with no network.
	 */
	markPaid(command: MarkPaidCommand): Promise<void>;
	/**
	 * A refund, a chargeback, or a failure that arrived after a success. Never
	 * reverses anything — see `state.ts`. Must not throw.
	 */
	onOperatorAttention(signal: OperatorSignal, event: NormalizedEvent): void;
}

export async function handleWebhook(
	raw: RawWebhook,
	deps: WebhookDeps
): Promise<WebhookOutcome> {
	const provider = deps.provider.id;

	/* 1 — SIGNATURE. First. Always. */
	const verdict = await deps.provider.verifyWebhook(raw);
	if (!verdict.ok) {
		if (verdict.reason === 'not_configured') {
			// 503, not 401: the sender may well be legitimate and we simply cannot
			// tell. A 401 here would teach a correctly-configured provider that its
			// secret is wrong.
			return { status: 503, code: 'provider_not_configured', fields: { provider } };
		}
		return {
			status: 401,
			code: 'signature_invalid',
			fields: { provider, reason: verdict.reason }
		};
	}

	/* 2 — PARSE. Only now is this JSON rather than a string from the internet. */
	let body: unknown;
	try {
		body = JSON.parse(raw.body) as unknown;
	} catch {
		return { status: 400, code: 'malformed_body', fields: { provider } };
	}

	/* 3 — NORMALISE. */
	const event = deps.provider.parseEvent(body, raw.headers);
	if (event === null) {
		// A signed event of a type this product does not act on. 200, or it is
		// retried forever.
		return { status: 200, code: 'ignored_event_type', fields: { provider } };
	}
	if (event.eventId.length === 0) {
		return { status: 400, code: 'unparseable_event', fields: { provider } };
	}

	const base = {
		provider,
		event_id: event.eventId,
		event_kind: event.kind,
		collection_id: event.collectionId
	};

	/* 4 — DEDUPE, on the provider's event id. */
	if (await deps.store.hasSeenEvent(provider, event.eventId)) {
		return { status: 200, code: 'replayed', fields: base };
	}

	/* 5 — THE SHARED STATE MACHINE. */
	// With no collection id there is nothing to key facts on. `transition` still
	// runs — it is what decides that an unattributable success is a no-op rather
	// than a guess — but the result is not persisted against any collection.
	const facts =
		event.collectionId === null ? INITIAL_FACTS : await deps.store.factsFor(event.collectionId);
	const { next, effect } = transition(facts, event);

	/* 6 — APPLY. The only database write in this file. */
	const applied = await applyEffect(effect, event, deps);
	if (applied === 'failed') {
		// Deliberately NOT recorded as seen, and facts deliberately not saved. The
		// provider retries; the retry must be able to do the work.
		return { status: 500, code: 'apply_failed', fields: base };
	}

	/* 7 — RECORD. After success, never before. */
	if (event.collectionId !== null) await deps.store.saveFacts(event.collectionId, next);
	/*
	 * With one exception: a verified success we could not apply — an unlisted
	 * currency, or a payment carrying no collection id — is deliberately NOT
	 * remembered. The provider will not redeliver it (we answered 200, which we
	 * must, or it retries for days and then disables the endpoint), so the only
	 * remaining route back is a human replaying it from the provider dashboard
	 * once the cause is fixed. Recording the id here would make the dedupe check
	 * at step 4 reject that replay, and the payment would be lost for good.
	 *
	 * Reprocessing costs nothing: `mark_collection_paid` is guarded by
	 * `and paid is false`, and `paid` is absorbing in `state.ts`.
	 */
	const rememberable = effect.kind !== 'operator_attention' || !isUnappliedSuccess(effect.signal);
	if (rememberable) await deps.store.recordEvent(provider, event.eventId);

	return {
		status: 200,
		code: applied,
		fields: { ...base, effect: effect.kind, ...detailOf(effect) }
	};
}

/**
 * The one field that says WHICH no-op or WHICH signal this was.
 *
 * Without it every `payment.captured`/`order.paid` pair and every permanently
 * unapplied payment log the same `effect:"none"` line, and the log cannot tell
 * routine from disastrous. Both values are closed unions declared in `state.ts`
 * — stable codes, never content, never anything from the body (TECH.md §6).
 */
function detailOf(effect: PaymentEffect): Readonly<Record<string, string>> {
	switch (effect.kind) {
		case 'none':
			return { reason: effect.reason };
		case 'operator_attention':
			return { signal: effect.signal };
		case 'mark_paid':
			return {};
	}
}

async function applyEffect(
	effect: PaymentEffect,
	event: NormalizedEvent,
	deps: WebhookDeps
): Promise<'applied' | 'noop' | 'operator_attention' | 'failed'> {
	switch (effect.kind) {
		case 'none':
			return 'noop';

		case 'operator_attention':
			// Must not throw: a refund we cannot report is still not a reason to
			// make the provider redeliver a refund.
			try {
				deps.onOperatorAttention(effect.signal, event);
			} catch {
				/* the signal is best effort; the payment state is not affected */
			}
			return 'operator_attention';

		case 'mark_paid':
			try {
				await deps.markPaid({
					collectionId: effect.collectionId,
					provider: effect.provider,
					providerRef: effect.providerRef,
					currency: effect.amount.currency,
					amountMinor: effect.amount.minor
				});
				return 'applied';
			} catch {
				// The error is not inspected and not attached: a PostgREST error body
				// can quote a row (TECH.md §6). The route logs the code only.
				return 'failed';
			}
	}
}
