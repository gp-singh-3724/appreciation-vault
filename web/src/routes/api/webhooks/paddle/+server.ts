/**
 * POST /api/webhooks/paddle
 *
 * Configure this URL as a Paddle notification destination with the events
 * `transaction.completed`, `transaction.paid`, `transaction.payment_failed` and
 * `adjustment.created`, then copy that destination's secret key
 * (`pdl_ntfset_…`) into `PADDLE_WEBHOOK_SECRET`. It is per-destination and is
 * not the API key.
 *
 * The signature is over `${ts}:${rawBody}`, not the body alone — see
 * `$lib/server/payments/paddle.ts`. As with Razorpay: verify first, dedupe on
 * `event_id`, call `public.mark_collection_paid` as service_role, and never
 * schedule anything.
 */

import type { RequestHandler } from './$types';
import { handleProviderWebhook } from '$lib/server/payments/route';

export const POST: RequestHandler = ({ request, platform }) =>
	handleProviderWebhook('paddle', request, platform);
