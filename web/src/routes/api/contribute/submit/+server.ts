/**
 * POST /api/contribute/submit — the write.
 *
 * Authorization: Bearer <session token from /api/contribute/session>
 *
 * In:  { op_id, prompt_id, body: { what_happened, why_it_mattered },
 *        author_display_name?, author_timezone?, body_lang?,
 *        event_date?, event_date_precision?, media? }
 * Out: { item_id, receipt_secret, replayed }
 *
 * ── Three product rules this route is the last line of defence for ────────
 *
 * 1. IT NEVER JUDGES THE MESSAGE. There is no length floor, no adjective
 *    filter, no specificity score, and no way to add one without editing this
 *    comment. PROMPTS.md §4: the nudge is a client concern, it appears once, it
 *    is dismissible, it never repeats, and it NEVER BLOCKS — *a generic message
 *    is worth more than no message.* The only rejection with content in it is
 *    "what_happened is empty", which is what the database says too.
 *
 * 2. NO AI. Nothing here rewrites, drafts, scores, summarises or suggests. The
 *    body goes to Postgres in the two fields the contributor typed it into.
 *
 * 3. THE BODY STAYS STRUCTURED. `{ what_happened, why_it_mattered }` in, two
 *    separate RPC parameters out. It is never flattened into one string on the
 *    way — the two-field scaffold is the whole specificity mechanic
 *    (STRATEGY.md §4.1) and a helpful `join('\n\n')` would quietly delete it.
 *
 * ── The receipt ──────────────────────────────────────────────────────────
 *
 * `receipt_secret` is returned exactly once, by the database, and only its
 * sha256 is stored. It is the only route a contributor with no account has back
 * to their own message (FEATURES.md §3.1, `consent_author_revocable`), so the
 * client must persist it locally. It is never logged, here or anywhere.
 */

import type { RequestHandler } from './$types';
import { submitContribution } from '$lib/server/contribute';
import { serverConfig } from '$lib/server/env';
import { ApiError, bearerToken, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { idempotencyStoreFor } from '$lib/server/idempotency';
import { mediaCommitterFor } from '$lib/server/media/commit.server';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { SubmitRequest } from '$lib/server/schemas';
import { requireSession } from '$lib/server/session';

export const POST: RequestHandler = ({ request, url, platform, getClientAddress }) =>
	handle('contribute.submit', async () => {
		requireSameOrigin(request, url);

		const config = serverConfig(platform);
		const session = await requireSession(config, bearerToken(request), 'submit');

		/*
		 * FEATURES.md §4.6 — "write anything to this person" is an abuse vector.
		 * Keyed by collection AND caller, so one address cannot flood one vault
		 * and one address cannot fan out across many. The authoritative caps stay
		 * in the database: `max_submissions` on the link, and the ten-per-minute
		 * burst check inside `app.resolve_link()` under the link's row lock.
		 */
		const limiter = rateLimiterFor(platform);
		const verdict = await limiter.consume(
			`submit:${session.collectionId}:${getClientAddress()}`,
			RATE_LIMITS.submit
		);
		if (!verdict.allowed) throw new ApiError('too_many_requests', verdict.retryAfter);

		const parsed = SubmitRequest.safeParse(await readJson(request));
		// The error carries a code and nothing else: a validation failure that
		// quoted the offending value back would be message content in a response
		// body, and from there in a console, a breadcrumb and a support ticket.
		if (!parsed.success) throw new ApiError('bad_request');

		const { result, replayed } = await submitContribution(
			config,
			session,
			parsed.data,
			idempotencyStoreFor(platform),
			mediaCommitterFor(platform)
		);

		return json(
			{
				item_id: result.item_id,
				receipt_secret: result.receipt_secret,
				/** True when this was a retry of an op id already written. */
				replayed
			},
			replayed ? 200 : 201
		);
	});
