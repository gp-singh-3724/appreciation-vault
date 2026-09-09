/**
 * The part of a webhook endpoint that is identical for every provider.
 *
 * Both `+server.ts` files under `src/routes/api/webhooks/` are four lines long
 * because everything that could be got wrong lives here and in `webhook.ts`.
 * Two endpoints diverging in how they read a body or when they verify a
 * signature is exactly the failure mode "one interface, two adapters" exists to
 * prevent.
 */

import { log } from '$lib/log';
import { paymentRegistry, serviceRoleConfig, type PlatformLike } from './config';
import { markCollectionPaid } from './service_rpc';
import { paymentStoreFor } from './store';
import type { ProviderId, RawWebhook } from './provider';
import { handleWebhook, type WebhookOutcome } from './webhook';

/**
 * 128 KiB. A payment webhook is a small JSON object — Paddle's largest
 * transaction payload is a few KiB — and the body must be buffered in full
 * before the signature can be computed over it, so an unbounded read is an
 * unauthenticated memory amplifier on a public endpoint.
 *
 * Note this cap is applied BEFORE verification, unlike everything else. It has
 * to be: you cannot verify a body you have refused to receive. It is a size
 * check on bytes, not a decision about their contents.
 */
const MAX_WEBHOOK_BYTES = 128 * 1024;

export async function handleProviderWebhook(
	providerId: ProviderId,
	request: Request,
	platform: PlatformLike | undefined
): Promise<Response> {
	const event = `webhook.${providerId}`;

	const registry = paymentRegistry(platform);
	const provider = registry.get(providerId);
	if (provider === null) {
		log('error', `${event}.no_adapter`, { provider: providerId });
		return respond({ status: 503, code: 'provider_not_configured', fields: {} });
	}

	/*
	 * The RAW bytes. Not `request.json()`, and not re-serialised afterwards:
	 * every provider signs the exact bytes it sent, and `JSON.stringify(
	 * JSON.parse(x))` is not `x`.
	 */
	let body: string;
	try {
		const buffer = await request.arrayBuffer();
		if (buffer.byteLength > MAX_WEBHOOK_BYTES) {
			log('warn', `${event}.oversize`, { provider: providerId, bytes: buffer.byteLength });
			return respond({ status: 400, code: 'malformed_body', fields: {} });
		}
		body = new TextDecoder().decode(buffer);
	} catch {
		return respond({ status: 400, code: 'malformed_body', fields: {} });
	}

	/*
	 * The service-role config is resolved BEFORE the pipeline runs but is only
	 * used inside `markPaid`. Resolving it here means a deployment with no key
	 * answers 503 (retry us) rather than 200 (never send that again) — an
	 * unactioned 200 is a permanently lost payment.
	 */
	const service = serviceRoleConfig(platform);

	const outcome = await handleWebhook(
		{ headers: request.headers, body, receivedAt: new Date() },
		{
			provider,
			store: paymentStoreFor(platform),
			async markPaid(command) {
				if (service === null) throw new Error('service role not configured');
				await markCollectionPaid(service, {
					collectionId: command.collectionId,
					provider: command.provider,
					providerRef: command.providerRef,
					currency: command.currency,
					amountMinor: command.amountMinor
				});
			},
			onOperatorAttention(signal, normalized) {
				/*
				 * A refund or chargeback. Logged at `warn` with identifiers only —
				 * never an amount description, never anything from the body beyond
				 * provider ids. It does NOT reverse the payment: STRATEGY.md §3, and
				 * `state.ts` has no effect that could.
				 */
				log('warn', `${event}.operator_attention`, {
					provider: providerId,
					signal,
					collection_id: normalized.collectionId,
					payment_ref: normalized.providerRef
				});
			}
		}
	);

	log(outcome.status >= 500 ? 'error' : outcome.status >= 400 ? 'warn' : 'info', `${event}.${outcome.code}`, outcome.fields);

	return respond(outcome);
}

/**
 * The response body is a bare status word. A provider reads the status code and
 * nothing else, so there is nothing to say — and an endpoint that echoes what it
 * understood is an oracle for anyone probing it with unsigned bodies.
 */
function respond(outcome: WebhookOutcome): Response {
	return new Response(JSON.stringify({ status: outcome.status === 200 ? 'ok' : 'rejected' }), {
		status: outcome.status,
		headers: {
			'content-type': 'application/json; charset=utf-8',
			'cache-control': 'no-store, private',
			'x-content-type-options': 'nosniff',
			'x-robots-tag': 'noindex, nofollow, noarchive'
		}
	});
}
