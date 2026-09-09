/**
 * POST /api/webhooks/razorpay
 *
 * Configure this URL in the Razorpay dashboard (Settings → Webhooks) with the
 * events `payment.captured`, `payment.failed`, `order.paid`,
 * `refund.processed` and `payment.dispute.created`, and a webhook secret that
 * is NOT the API key secret.
 *
 * Everything of consequence is in `$lib/server/payments`:
 *
 *  - the signature is verified over the RAW body before anything else happens;
 *  - the handler is idempotent on `X-Razorpay-Event-Id`;
 *  - `public.mark_collection_paid` is called with the SERVICE ROLE key,
 *    server-side only. `$lib/server` is a SvelteKit-enforced boundary, so this
 *    module cannot be imported from a component or a universal load.
 *
 * There is no `requireSameOrigin` here, unlike every other write endpoint in
 * this app: the caller is Razorpay, cross-origin by definition, and it sends no
 * Origin header. The HMAC is the authentication.
 *
 * There is no rate limiter here either. It would throttle a provider retrying a
 * payment we failed to record — the one caller whose retries we depend on —
 * and it would defend nothing, because an unsigned request is refused after one
 * HMAC.
 */

import type { RequestHandler } from './$types';
import { handleProviderWebhook } from '$lib/server/payments/route';

export const POST: RequestHandler = ({ request, platform }) =>
	handleProviderWebhook('razorpay', request, platform);
